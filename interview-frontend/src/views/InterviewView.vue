<template>
  <div class="page interview">
    <el-card v-if="detail" class="interview-card">
      <div class="head">
        <b class="marker-title">{{ detail.positionName }} · 模拟面试</b>
        <span class="progress">进度 {{ currentIndex + 1 }}/{{ detail.questionItems.length }} · 第 {{ current?.questionIndex }} 题 · 追问 {{ current?.followUpCount }}/2</span>
        <el-tag :type="statusType">{{ statusText }}</el-tag>
        <span class="spacer" />
        <el-button v-if="detail.status === 'IN_PROGRESS'" type="warning" plain @click="finishDialog = true">提前结束本场</el-button>
        <el-button v-if="detail.status === 'PENDING_REPORT'" type="primary" :loading="reporting" @click="genReport">生成报告</el-button>
        <el-button v-if="detail.status === 'COMPLETED'" type="primary" @click="$router.push(`/report/${detail.id}`)">查看报告</el-button>
        <el-button v-if="transferReady" type="success" plain @click="goTransfer">生成迁移对照</el-button>
      </div>

      <el-alert v-if="detail.status === 'ABANDONED'" type="info" :closable="false"
        title="本场面试已超时放弃（超过 24 小时未活动），以下为作答记录回放" class="mb" />
      <el-alert v-if="transferSource && detail.status === 'IN_PROGRESS'" type="info" :closable="false" class="mb"
        title="本场来自复习队列的变式复答；答完后可一键带入首答与本次复答，生成匿名迁移对照。" />

      <div class="chat" ref="chatBox">
        <template v-for="item in visibleItems" :key="item.id">
          <div class="q-divider">第 {{ item.questionIndex }} 题 · {{ catName(item.category) }} · {{ diffName(item.difficulty) }}</div>
          <div v-for="(r, i) in item.rounds" :key="i" :class="['bubble', r.role === 'USER' ? 'mine' : 'ai', { superseded: r.evidenceStatus === 'SUPERSEDED', correction: r.supersedesSeq != null }]">
            <div class="meta">{{ r.role === 'USER' ? '我' : 'AI 面试官' }}
              <span v-if="r.role === 'USER' && r.finalizedAt" class="time">已定稿 ✓ {{ fmt(r.finalizedAt) }}</span>
              <el-tag v-if="r.evidenceStatus === 'SUPERSEDED'" size="small" type="info" effect="plain">已作废 · 不再引用</el-tag>
              <el-tag v-if="r.supersedesSeq != null" size="small" type="warning" effect="plain">跨轮改口 · 更正 R{{ r.supersedesSeq }}</el-tag>
              <el-tag v-if="r.retryCount > 0" size="small" effect="plain">同轮重试 {{ r.retryCount }} 次</el-tag>
            </div>
            <div class="content">{{ r.content }}</div>
            <div v-if="r.evidenceStatus === 'SUPERSEDED' && r.revisionNote" class="revision">{{ r.revisionNote }}</div>
            <div v-if="r.supersedesSeq != null && r.revisionNote" class="revision">{{ r.revisionNote }}</div>
          </div>
          <!-- 追问生成失败（C1/C3）：答案已存，可重试 -->
          <div v-if="item.id === current?.id && followUpFailed(item)" class="fup-failed">
            <el-alert type="error" :closable="false" title="追问生成失败，答案已保存">
              <el-button size="small" type="primary" :loading="retrying" @click="retryFup(item)">重试生成追问</el-button>
            </el-alert>
          </div>
        </template>
        <div v-if="thinking" class="bubble ai"><div class="meta">AI 面试官</div><div class="content dim">正在生成追问…</div></div>
      </div>

      <div v-if="detail.status === 'IN_PROGRESS' && !waitingFup && canCorrect" class="correct-row">
        <el-checkbox v-model="correcting">这是对前文事实的更正（旧说法作废，不再多开一轮追问）</el-checkbox>
      </div>
      <div class="answering-context" v-if="detail.status === 'IN_PROGRESS' && !waitingFup && answeringLabel">
        {{ answeringLabel }}
      </div>
      <div class="input-bar" v-if="detail.status === 'IN_PROGRESS' && !waitingFup">
        <el-input v-model="answerText" type="textarea" :rows="4" maxlength="2000" show-word-limit
          placeholder="输入你的回答（1–2000 字，提交即定稿不可修改）。提交只作用于上方标明的题目与轮次。Ctrl+Enter 快速提交" @keydown.ctrl.enter="submit" />
        <el-button type="primary" :loading="submitting" @click="submit">提交定稿</el-button>
      </div>
      <div class="hint" v-if="detail.status === 'IN_PROGRESS' && waitingFup">请先完成当前追问</div>
    </el-card>

    <el-dialog v-model="finishDialog" title="提前结束本场面试？" width="420">
      <p>未作答的题目将标记「未作答」，不计分也不记 0 分；已答题照常评估。此操作不可撤销。</p>
      <template #footer>
        <el-button @click="finishDialog = false">继续答题</el-button>
        <el-button type="warning" :loading="finishing" @click="doFinish">确认结束</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { apiSessionDetail, apiSubmitAnswer, apiRetryFollowUp, apiFinish, apiGenerateReport, followUpStreamUrl } from '../api/http'
import { newAnswerToken } from '../api/session'
import { ApiError, ERROR_TEXT } from '../api/error'

const route = useRoute()
const router = useRouter()
const sessionId = Number(route.params.sessionId)

const detail = ref(null)
const answerText = ref('')
const submitting = ref(false)
const retrying = ref(false)
const finishing = ref(false)
const reporting = ref(false)
const finishDialog = ref(false)
const thinking = ref(false)
const chatBox = ref(null)
const correcting = ref(false)

const CAT = { TECH: '技术知识', PROJECT: '项目深挖', SCENARIO: '场景题', BEHAVIOR: '行为题' }
const DIFF = { EASY: '简单', MEDIUM: '中等', HARD: '困难' }
const catName = (c) => CAT[c] || c
const diffName = (d) => DIFF[d] || d
const fmt = (t) => (t || '').slice(11, 19)

/** 未闭环题 = 最后一轮是 INTERVIEWER，或主问未答（与后端 ANSWER_ORDER_INVALID 口径一致） */
function openItem(item) {
  if (!item.rounds?.length) return true
  const last = item.rounds[item.rounds.length - 1]
  return last.role === 'INTERVIEWER'
}

const visibleItems = computed(() => {
  if (!detail.value) return []
  const items = detail.value.questionItems
  const curIdx = items.findIndex(openItem)
  // 只渲染已闭环题 + 当前题（未来题的主问不提前展示）
  return curIdx === -1 ? items : items.slice(0, curIdx + 1)
})

const current = computed(() => {
  const items = detail.value?.questionItems || []
  return items.find(openItem) || null
})

const currentIndex = computed(() => {
  const items = detail.value?.questionItems || []
  const idx = items.findIndex(openItem)
  return idx === -1 ? items.length - 1 : idx
})

/** 当前题的最新追问轮 PENDING = 等待 AI（真实 Provider 场景）；FAILED = 可重试 */
function latestFupState(item) {
  const fups = (item.rounds || []).filter(r => r.role === 'INTERVIEWER' && r.seq > 0)
  return fups.length ? fups[fups.length - 1].followUpState : null
}
const waitingFup = computed(() => current.value && ['PENDING'].includes(latestFupState(current.value)))
/** 输入框上方的上下文回显：标明本次定稿会落到哪一题、主问还是第几轮追问，避免答非所问 */
const answeringLabel = computed(() => {
  const item = current.value
  const rounds = item?.rounds || []
  const last = rounds[rounds.length - 1]
  if (!item || !last || last.role !== 'INTERVIEWER' || !last.content) return ''
  // seq 是轮内序号（主问 0 / 答 1 / 追问 2…），追问序号要按 INTERVIEWER 追问轮数数
  const fupCount = rounds.filter(r => r.role === 'INTERVIEWER' && r.seq > 0).length
  const kind = fupCount > 0 ? `追问 ${fupCount}` : '主问'
  const brief = last.content.length > 42 ? last.content.slice(0, 42) + '…' : last.content
  return `正在回答：第 ${item.questionIndex} 题 · ${kind} —— ${brief}`
})
function followUpFailed(item) { return latestFupState(item) === 'FAILED' && item.id === current.value?.id && thinking.value === false }
/** 只有回答追问时才可能出现“更正前文”；主问阶段由后端拒绝显式更正 */
const canCorrect = computed(() => {
  const rounds = current.value?.rounds || []
  const last = rounds[rounds.length - 1]
  return last?.role === 'INTERVIEWER' && last?.seq > 0
})
/** P2：从复习队列到期变式复答进入时，URL 携带首答会话/原题/能力项；本场闭环后可一键带入对照。 */
const transferSource = computed(() => route.query.transfer === '1' && !!route.query.firstSessionId && !!route.query.competencyCode)
const transferReady = computed(() => {
  if (!transferSource.value || !detail.value) return false
  if (!['PENDING_REPORT', 'COMPLETED'].includes(detail.value.status)) return false
  return Boolean(detail.value.questionItems?.[0]?.questionId)
})
function goTransfer() {
  const item = detail.value.questionItems[0]
  router.push({
    path: '/transfer',
    query: {
      positionId: detail.value.positionId, competencyCode: route.query.competencyCode,
      firstQuestionId: route.query.firstQuestionId, variantQuestionId: item.questionId,
      firstSessionId: route.query.firstSessionId, variantSessionId: sessionId
    }
  })
}

// ---------- SSE 追问流（A6）：替代前端盲等，后端 READY/PENDING/FAILED/超时四态实时推送 ----------
let es = null            // 当前 EventSource 连接
let sseRetries = 0       // 连接层断线自动重订次数（防无限循环）

function closeStream() {
  if (es) { es.close(); es = null }
}

function onFupArrived() {
  // follow_up / done 事件：追问已落库（READY），刷新详情渲染新轮次
  closeStream()
  sseRetries = 0
  load()
}

function onBusinessError() {
  // 带数据的 error 事件：FOLLOW_UP_FAILED / FOLLOW_UP_TIMEOUT → 刷详情，UI 显示失败重试
  closeStream()
  sseRetries = 0
  thinking.value = false
  load()
}

function subscribeFollowUp() {
  const item = current.value
  if (!item || detail.value?.status !== 'IN_PROGRESS') return
  if (latestFupState(item) !== 'PENDING') { thinking.value = false; sseRetries = 0; return }
  closeStream()
  thinking.value = true
  es = new EventSource(followUpStreamUrl(sessionId, item.id))
  es.addEventListener('follow_up', onFupArrived)
  es.addEventListener('done', onFupArrived)
  // 注意：连接层断线也触发 'error' 事件但不带 data；业务错误（MessageEvent）带 data
  es.addEventListener('error', (e) => { if (e.data) onBusinessError() })
  es.onerror = () => {
    // 连接层错误：409（追问已就绪）/ 超时 / 断开 → 刷详情看真实状态，仍 PENDING 则最多重订 2 次
    closeStream()
    load().then(() => {
      if (latestFupState(current.value) === 'PENDING' && sseRetries < 2) {
        sseRetries += 1
        subscribeFollowUp()
      }
    })
  }
}

onBeforeUnmount(closeStream)

const statusType = computed(() => ({ IN_PROGRESS: 'primary', PENDING_REPORT: 'warning', COMPLETED: 'success', ABANDONED: 'info' }[detail.value?.status] || 'info'))
const statusText = computed(() => ({ IN_PROGRESS: '进行中', PENDING_REPORT: '待生成报告', COMPLETED: '已完成', ABANDONED: '已放弃' }[detail.value?.status] || ''))

onMounted(load)

async function load() {
  try {
    detail.value = await apiSessionDetail(sessionId)
    answerText.value = ''
    correcting.value = false
    await nextTick()
    if (chatBox.value) chatBox.value.scrollTop = chatBox.value.scrollHeight
    // 刷新后如当前题处于 PENDING（生成中），自动恢复 SSE 订阅
    subscribeFollowUp()
  } catch (e) {
    if (e instanceof ApiError) { ElMessage.error(e.message); router.push('/history') }
  }
}

async function submit() {
  const item = current.value
  // 追问生成中输入区已隐藏；此处再兜底一层，防止快捷键等路径误提交
  if (!item || waitingFup.value) return
  if (!item || !answerText.value.trim()) return ElMessage.warning('请输入回答内容')
  submitting.value = true
  try {
    const result = await apiSubmitAnswer(sessionId, {
      questionItemId: item.id,
      content: answerText.value.trim(),
      answerToken: newAnswerToken(),
      clientVersion: detail.value.version,
      correctsPrevious: canCorrect.value ? correcting.value : false
    })
    thinking.value = result.followUpState === 'PENDING'
    await load()
    if (result.sessionFinished) ElMessage.success('本场题目已答完，可生成报告')
  } catch (e) {
    if (e instanceof ApiError) {
      ElMessage.error(ERROR_TEXT[e.code] || e.message)
      if (e.code === 'VERSION_CONFLICT' || e.code === 'SESSION_STATE_CONFLICT') await load()
    }
  } finally { submitting.value = false }
}

async function retryFup(item) {
  retrying.value = true
  try {
    const r = await apiRetryFollowUp(sessionId, item.id)
    thinking.value = r.followUpState === 'PENDING'
    await load()
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(ERROR_TEXT[e.code] || e.message)
  } finally { retrying.value = false }
}

async function doFinish() {
  finishing.value = true
  try {
    await apiFinish(sessionId)
    finishDialog.value = false
    await load()
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(ERROR_TEXT[e.code] || e.message)
  } finally { finishing.value = false }
}

async function genReport() {
  reporting.value = true
  try {
    const r = await apiGenerateReport(sessionId)
    router.push(`/report/${sessionId}`)
    if (r.status === 'FAILED') ElMessage.error('报告生成失败，可在报告页重新生成')
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(ERROR_TEXT[e.code] || e.message)
  } finally { reporting.value = false }
}
</script>

<style scoped>
/* 统一大聊天框：整卡撑满视口剩余高度，消息区内滚，输入框钉底 */
.page.interview {
  height: calc(100vh - 96px);
  min-height: 560px;
  display: flex;
}
.interview-card { flex: 1; display: flex; flex-direction: column; overflow: hidden; }
.interview-card :deep(.el-card__body) {
  flex: 1; min-height: 0;
  display: flex; flex-direction: column;
  padding: 16px 20px;
}

/* 卡内标题行：与下方对话区分区（浅暖灰带 + 发丝边），沿用全站页头语言 */
.head {
  position: relative;
  display: flex; align-items: center; gap: 12px; flex-shrink: 0;
  margin: -16px -16px 12px; padding: 14px 16px 15px;
  background: var(--scoot-surface-head); border-bottom: 1px solid #E3E0D4;
  border-radius: 10px 10px 0 0;
}
.head b { font-size: 16px; font-weight: 600; letter-spacing: -0.01em; }
.progress { color: #909399; font-size: 13px; }
.spacer { flex: 1; }
.mb { margin-bottom: 12px; }
.chat {
  flex: 1; min-height: 0; overflow-y: auto; padding: 14px;
  background: #F7F6F1; border: 1px solid #E3E0D4; border-radius: 8px;
  display: flex; flex-direction: column; gap: 10px;
}
.q-divider { font-size: 12px; color: var(--scoot-ink-body); text-align: center; border-top: 1px dashed var(--scoot-line-soft); padding-top: 8px; }
.bubble { max-width: 78%; padding: 8px 12px; border-radius: 8px; font-size: 14px; }
.bubble.ai { background: #fff; border: 1px solid var(--scoot-line-card); align-self: flex-start; }
.bubble.mine { background: var(--scoot-yellow); color: var(--scoot-black); align-self: flex-end; }
.bubble.superseded { opacity: .68; border-style: dashed; }
.bubble.superseded .content { text-decoration: line-through; }
.bubble.correction { box-shadow: inset 3px 0 0 #9a7d00; }
.meta .el-tag { margin-left: 6px; vertical-align: middle; }
.revision { margin-top: 6px; font-size: 11px; line-height: 1.55; color: #6b5a16; border-top: 1px dashed rgba(90, 80, 40, .25); padding-top: 4px; }
.meta { font-size: 11px; color: var(--scoot-ink-muted); margin-bottom: 4px; }
.time { margin-left: 6px; }
.content { white-space: pre-wrap; }
.dim { color: var(--scoot-ink-muted); }
.fup-failed { max-width: 78%; align-self: flex-start; }
.correct-row { margin-top: 10px; flex-shrink: 0; }
.correct-row .el-checkbox { height: auto; font-size: 12px; color: #6b5a16; white-space: normal; }
.input-bar { display: flex; gap: 10px; margin-top: 12px; align-items: flex-end; flex-shrink: 0; }
.input-bar .el-textarea { flex: 1; }
/* 正在回答回显：黄条左侧标 + 浅暖底，提示本次定稿的归属轮次（防止追问切换后答非所问） */
.answering-context {
  flex-shrink: 0; margin-top: 12px;
  font-size: 12px; line-height: 1.5; color: var(--scoot-ink-body);
  background: #FAF8F1; border-left: 3px solid var(--scoot-yellow);
  padding: 6px 10px; border-radius: 0 6px 6px 0;
}
.hint { margin-top: 8px; color: var(--scoot-warn); font-size: 13px; flex-shrink: 0; }

@media (max-width: 860px) {
  .page.interview { height: auto; min-height: 0; }
  .chat { max-height: 55vh; flex: none; }
}
</style>
