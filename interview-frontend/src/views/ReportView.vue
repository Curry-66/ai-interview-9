<template>
  <div class="page">
    <el-card v-if="r && r.status === 'COMPLETED'">
      <div class="head">
        <b>评估报告 · {{ r.sessionId }}</b>
        <el-tag type="success">已完成 {{ fmt(r.generatedAt) }}</el-tag>
        <span class="spacer" />
        <el-button plain :loading="exporting === 'md'" @click="download('md')">导出 Markdown</el-button>
        <el-button plain :loading="exporting === 'json'" @click="download('json')">导出 JSON</el-button>
        <el-button type="primary" :loading="makingPlan" @click="makePlan">生成练习计划</el-button>
      </div>

      <div class="total">
        <div class="score">{{ r.totalScore }}<span class="of"> / 5</span></div>
        <div class="sub">综合得分 · 计分题数 {{ r.answeredCount }}（未作答不计入分母）</div>
      </div>

      <h4><span class="marker-title">能力雷达</span>（四维综合，1–5 分）</h4>
      <div class="radar-wrap">
        <div ref="radarEl" class="radar"></div>
      </div>

      <h4><span class="marker-title">内容四维</span>（1–5 分，每条评分附评语）</h4>
      <!-- 四维从四张等宽卡改成一张卡里的紧凑行：分数一列、评语一列，打破模板感 -->
      <div class="dim-list">
        <div class="dim-row" v-for="(label, key) in dims" :key="key">
          <div class="dim-score">{{ p4(key)?.score ?? '—' }}</div>
          <div class="dim-main">
            <div class="dim-name">{{ label }}</div>
            <div class="dim-comment">{{ p4(key)?.comment || '该维度本次评估失败' }}</div>
          </div>
          <div class="dim-refs" v-if="p4(key)?.kbRefs?.length">引用：{{ p4(key).kbRefs.join('、') }}</div>
        </div>
      </div>

      <h4><span class="marker-title">表达指标</span></h4>
      <!-- 纯文本作答测不出语速/清晰度：三个「—」并排会像数据丢了，改成一句话说清为什么空 -->
      <div class="grid expr" v-if="hasExpression">
        <el-card shadow="never"><b>语速</b><div>{{ r.payload.expression.speedWpm }} 字/分</div></el-card>
        <el-card shadow="never"><b>清晰度</b><div>{{ r.payload.expression.clarity }} <small>参考值</small></div></el-card>
        <el-card shadow="never"><b>自信度</b><div>{{ r.payload.expression.confidence }} <small>参考值</small></div></el-card>
      </div>
      <p v-else class="expr-note">
        这一场是文字作答。语速、清晰度、自信度要从语音里测，所以这里留空——它们只影响表达印象分，不参与上面的四维评分。
      </p>

      <h4><span class="marker-title">逐题点评</span></h4>
      <el-table :data="r.payload?.perQuestion || []" size="small">
        <el-table-column prop="questionIndex" label="题号" width="60" />
        <el-table-column prop="category" label="题型" width="90">
          <template #default="{ row }">{{ catName(row.category) }}</template>
        </el-table-column>
        <el-table-column label="得分" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.score == null" type="info">未作答</el-tag>
            <span v-else class="cell-mid">{{ row.score }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="comment" label="点评" />
        <el-table-column label="有效证据轮次" width="170">
          <template #default="{ row }">
            <el-tag v-for="k in row.validRoundKeys || []" :key="k" size="small" effect="plain" class="round-key">{{ k }}</el-tag>
            <span v-if="!(row.validRoundKeys || []).length" class="dim">—</span>
          </template>
        </el-table-column>
      </el-table>

      <template v-if="r.payload?.evidenceRounds?.length">
        <h4><span class="marker-title">轮次证据链</span>（评分只引用 VALID 轮；揭晓前被更正的旧说法标 SUPERSEDED）</h4>
        <div class="evidence-summary">
          <span>最终失败追问 <b>{{ r.payload?.retryRecovery?.failedFollowUps ?? 0 }}</b></span>
          <span>已就绪追问 <b>{{ r.payload?.retryRecovery?.readyFollowUps ?? 0 }}</b></span>
          <span>作废轮次 <b>{{ r.payload?.retryRecovery?.supersededRounds ?? 0 }}</b></span>
          <span>改口更正轮 <b>{{ r.payload?.retryRecovery?.revisionCount ?? 0 }}</b></span>
          <span>发生同轮重试 <b>{{ r.payload?.retryRecovery?.retriedRounds ?? 0 }}</b></span>
        </div>
        <el-table :data="r.payload.evidenceRounds" size="small" class="evidence-table">
          <el-table-column label="固定轮次号" width="92">
            <template #default="{ row }"><b class="round-key">{{ row.roundKey }}</b></template>
          </el-table-column>
          <el-table-column label="角色" width="86">
            <template #default="{ row }">{{ row.role === 'USER' ? '我' : '面试官' }}</template>
          </el-table-column>
          <el-table-column label="证据状态" width="98">
            <template #default="{ row }">
              <el-tag size="small" :type="row.evidenceStatus === 'SUPERSEDED' ? 'info' : 'success'">
                {{ row.evidenceStatus === 'SUPERSEDED' ? '已作废' : '有效' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="追问/重试" width="136">
            <template #default="{ row }">
              <span v-if="row.followUpState">{{ row.followUpState }}</span>
              <span v-if="row.retryCount > 0" class="retry">同轮重试 {{ row.retryCount }} 次</span>
              <span v-if="!row.followUpState && !(row.retryCount > 0)" class="dim">—</span>
            </template>
          </el-table-column>
          <el-table-column prop="content" label="该轮原话（取证）" min-width="240" show-overflow-tooltip />
          <el-table-column label="改口说明" min-width="200">
            <template #default="{ row }"><span v-if="row.revisionNote" class="revision-note">{{ row.revisionNote }}</span><span v-else class="dim">—</span></template>
          </el-table-column>
        </el-table>
        <div v-if="r.payload.kbEvidence?.length" class="kb-evidence">
          <b>kbRefs → 轮次映射</b>
          <div v-for="e in r.payload.kbEvidence" :key="e.code" class="kb-row">
            <el-tag size="small" type="warning" effect="plain">{{ e.code }}</el-tag>
            <span>有效轮次：{{ (e.validRoundKeys || []).join('、') || '—' }}</span>
            <span v-if="e.supersededRoundKeys?.length" class="revoked">作废轮次：{{ e.supersededRoundKeys.join('、') }}（不计入结论）</span>
            <span class="dim">引用位置：{{ (e.citedIn || []).join('、') }}</span>
          </div>
        </div>
      </template>

      <h4><span class="marker-title">亮点与不足</span></h4>
      <!-- 多条内容不能串成一段：逐条列出才有可读性 -->
      <ul class="feed feed-up" v-if="(r.payload?.highlights || []).length">
        <li v-for="(h, i) in r.payload.highlights" :key="'h' + i">
          <el-icon class="feed-ic"><CircleCheck /></el-icon><span>{{ h }}</span>
        </li>
      </ul>
      <p v-else class="dim feed-empty">本场没有值得单独表扬的亮点。</p>
      <ul class="feed feed-down" v-if="(r.payload?.weaknesses || []).length">
        <li v-for="(w, i) in r.payload.weaknesses" :key="'w' + i">
          <el-icon class="feed-ic"><Warning /></el-icon><span>{{ w }}</span>
        </li>
      </ul>
      <p v-else class="dim feed-empty">本场没有明显短板。</p>

      <h4><span class="marker-title">提升建议与练习计划</span></h4>
      <!-- 与「亮点与不足」同一套逐条格式：13px 行高、图标前缀；仅主题名加粗 -->
      <ul class="feed feed-plan" v-if="(r.payload?.plan || []).length">
        <li v-for="(p, i) in r.payload.plan" :key="'p' + i">
          <el-icon class="feed-ic"><Reading /></el-icon>
          <span><b>{{ p.topic }}</b><span v-if="p.kbRef" class="kb-ref">（{{ p.kbRef }}）</span> — {{ p.suggestion }}</span>
        </li>
      </ul>
      <p v-else class="dim feed-empty">本次报告未生成练习计划</p>
    </el-card>

    <el-card v-else-if="r && r.status === 'FAILED'">
      <el-result icon="error" title="报告生成失败" :sub-title="r.payload?.failReason || 'AI 输出未通过证据校验或服务异常'">
        <template #extra><el-button type="primary" :loading="regen" @click="gen">重新生成</el-button></template>
      </el-result>
    </el-card>

    <el-card v-else>
      <el-result icon="info" title="报告生成中" sub-title="请稍候，页面会自动刷新">
        <template #extra>
          <el-button :loading="true">等待中</el-button>
          <el-button @click="gen">手动刷新</el-button>
        </template>
      </el-result>
    </el-card>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch, onBeforeUnmount } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { CircleCheck, Warning, Reading } from '@element-plus/icons-vue'
import * as echarts from 'echarts/core'
import { RadarChart } from 'echarts/charts'
import { CanvasRenderer } from 'echarts/renderers'
import { apiGetReport, apiGenerateReport, apiExportReport, apiCreatePlan } from '../api/http'
import { ApiError } from '../api/error'

echarts.use([RadarChart, CanvasRenderer])

const route = useRoute()
const router = useRouter()
const sessionId = Number(route.params.sessionId)
const r = ref(null)
const regen = ref(false)
const exporting = ref('')
const makingPlan = ref(false)

const DIM_LABELS = { correctness: '技术正确性', depth: '知识深度', logic: '逻辑严谨性', match: '岗位匹配度' }
const dims = DIM_LABELS
const p4 = (key) => r.value?.payload?.contentScores?.[key]
/** 三项全空说明本场没有音频，而不是评估失败 */
const hasExpression = computed(() => {
  const e = r.value?.payload?.expression
  return !!e && [e.speedWpm, e.clarity, e.confidence].some((v) => v !== null && v !== undefined)
})
const CAT = { TECH: '技术知识', PROJECT: '项目深挖', SCENARIO: '场景题', BEHAVIOR: '行为题' }
const catName = (c) => CAT[c] || c
const fmt = (t) => (t || '').slice(0, 16).replace('T', ' ')

/* ---------- 能力雷达图 ---------- */
const radarEl = ref(null)
let chart = null

function renderRadar() {
  if (!radarEl.value || r.value?.status !== 'COMPLETED') return
  if (!chart) chart = echarts.init(radarEl.value)
  const order = Object.keys(DIM_LABELS)
  const values = order.map((k) => p4(k)?.score ?? 0)
  chart.setOption({
    animationDuration: 900,
    animationEasing: 'cubicOut',
    radar: {
      indicator: order.map((k) => ({ name: DIM_LABELS[k], max: 5 })),
      radius: '68%',
      splitNumber: 5,
      axisName: { color: 'var(--scoot-black)', fontSize: 13, fontWeight: 600 },
      splitArea: {
        areaStyle: { color: ['#fafaf8', '#f2f2ee'] }
      },
      splitLine: { lineStyle: { color: 'var(--scoot-line-soft)' } },
      axisLine: { lineStyle: { color: 'var(--scoot-line-soft)' } }
    },
    series: [{
      type: 'radar',
      data: [{
        value: values,
        name: '能力四维',
        symbolSize: 6,
        itemStyle: { color: 'var(--scoot-black)' },
        lineStyle: { color: 'var(--scoot-black)', width: 2.5 },
        areaStyle: { color: 'rgba(255, 233, 0, 0.55)' }
      }]
    }]
  })
}

// flush:'post' 确保 v-if 渲染出 .radar 容器后再 init（否则 radarEl 为 null 直接 return）
watch(() => r.value?.status, (v) => {
  if (v === 'COMPLETED') renderRadar()
  if (v === 'GENERATING') startPolling()   // 报告异步生成（2026-12-23）：轮询直到落定
  else stopPolling()
}, { flush: 'post' })

/** GENERATING 时每 2s 拉一次；COMPLETED/FAILED 停止 */
let pollTimer = null
function startPolling() {
  if (pollTimer) return
  pollTimer = setInterval(async () => {
    try {
      const v = await apiGetReport(sessionId)
      r.value = v
    } catch { /* 网络抖动下一轮再试 */ }
  }, 2000)
}
function stopPolling() {
  if (pollTimer) { clearInterval(pollTimer); pollTimer = null }
}
const onResize = () => chart?.resize()
window.addEventListener('resize', onResize)
onBeforeUnmount(() => {
  window.removeEventListener('resize', onResize)
  stopPolling()
  chart?.dispose()
  chart = null
})

onMounted(load)

async function load() {
  try { r.value = await apiGetReport(sessionId) }
  catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
}

async function gen() {
  regen.value = true
  try {
    r.value = await apiGenerateReport(sessionId)
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  } finally { regen.value = false }
}

async function download(format) {
  exporting.value = format
  try {
    const blob = await apiExportReport(sessionId, format)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `interview-report-${sessionId}.${format === 'md' ? 'md' : 'json'}`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
    ElMessage.success('报告已开始下载')
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  } finally {
    exporting.value = ''
  }
}

async function makePlan() {
  makingPlan.value = true
  try {
    await apiCreatePlan({ sessionId })
    ElMessage.success('已按这份报告的最弱维度生成计划')
    router.push('/plans')
  } catch (e) {
    if (e instanceof ApiError) {
      ElMessage.error(e.code === 'PLAN_EXISTS' ? '这份报告的计划已存在' : e.message)
    }
  } finally {
    makingPlan.value = false
  }
}

function again() {
  router.push('/history')
}
</script>

<style scoped>
/* 卡内标题行：与下方内容分区（浅暖灰带 + 发丝边），沿用全站页头语言 */
.head {
  position: relative;
  display: flex; align-items: center; gap: 12px;
  margin: -16px -16px 16px; padding: 14px 16px 15px;
  background: var(--scoot-surface-head); border-bottom: 1px solid #E3E0D4;
  border-radius: 10px 10px 0 0;
}
.head b { font-size: 17px; font-weight: 600; letter-spacing: -0.01em; }
.spacer { flex: 1; }
.total { text-align: center; padding: 12px 0 4px; }
.score {
  font-size: 42px; font-weight: 700; color: var(--scoot-black);
  display: inline-block; background: linear-gradient(transparent 55%, rgba(255, 233, 0, 0.85) 55%);
  padding: 0 10px;
}
.of { font-size: 16px; color: var(--scoot-ink-muted); }
.sub { color: var(--scoot-ink-body); font-size: 13px; }
.grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 12px; }
.grid.expr { grid-template-columns: repeat(3, 1fr); }
.grid.expr b { font-weight: 600; }

/* 内容四维：单卡紧凑行，分数一列对齐（tabular），行间发丝线分隔 */
.dim-list { border: 1px solid var(--scoot-line-head); border-radius: 12px; overflow: hidden; }
.dim-row {
  display: flex; align-items: flex-start; gap: 16px;
  padding: 12px 16px; background: #fff;
}
.dim-row + .dim-row { border-top: 1px solid #ECEAE0; }
.dim-score {
  flex-shrink: 0; width: 36px; text-align: center;
  font-size: 22px; font-weight: 600; font-variant-numeric: tabular-nums;
  color: var(--scoot-black); background: var(--scoot-surface-hover); border-radius: 8px; padding: 4px 0;
}
.dim-main { flex: 1; min-width: 0; }
.dim-name { font-size: 13px; font-weight: 600; color: var(--scoot-black); }
.dim-comment { font-size: 13px; color: var(--scoot-ink-strong); line-height: 1.6; margin-top: 2px; }
.dim-refs {
  /* 引用编号在 11px 下必须过 AA：原来的 var(--scoot-yellow-text) 只有 2.9:1（且此前 kbRefs 恒空，从没暴露过） */
  flex-shrink: 0;
  align-self: center;
  padding: 2px 8px; border-radius: 4px;
  font-size: 12px; line-height: 1.5;
  color: #5f5f59; background: var(--scoot-surface-hover);
}
.kb-ref { color: var(--scoot-ink-body); font-size: 13px; }
/* 亮点/不足逐条列出，线条图标前缀（原 ✅⚠️ emoji 换成图标，颜色取语义色加深档） */
.feed { list-style: none; margin: 8px 0 0; padding: 0; display: flex; flex-direction: column; gap: 8px; }
.feed li { display: flex; align-items: flex-start; gap: 8px; font-size: 13px; line-height: 1.7; color: var(--scoot-track); }
.feed-ic { margin-top: 4px; flex-shrink: 0; color: #529b2e; }
.feed-down .feed-ic { color: #b88230; }
.feed-down { margin-top: 12px; }
.feed-empty { margin: 8px 0 0; font-size: 13px; color: var(--scoot-ink-body); }
/* 建议条目复用同一套逐条格式，图标取中性灰，避免与语义色混淆 */
.feed-plan .feed-ic { color: #5f5f59; }
.feed-plan b { font-weight: 600; color: var(--scoot-black); }
.expr-note {
  margin: 0; padding: 12px;
  font-size: 13px; line-height: 1.65; color: var(--scoot-ink-strong);
  background: #F4F2EA; border-left: 3px solid var(--scoot-line-soft); border-radius: 4px;
}
.round-key { font-family: Consolas, 'Courier New', monospace; font-size: 11px; margin-right: 4px; }
.evidence-summary { display: flex; flex-wrap: wrap; gap: 8px 18px; padding: 10px 12px; background: #f7f5ee; border-radius: 6px; font-size: 12px; color: var(--scoot-ink-body); margin-bottom: 8px; }
.evidence-summary b { color: var(--scoot-black); font-variant-numeric: tabular-nums; }
.evidence-table { margin-bottom: 12px; }
.retry { margin-left: 6px; color: #8a6500; }
.revision-note { font-size: 12px; line-height: 1.65; color: #6b5a16; }
.kb-evidence { background: #faf8f1; border: 1px solid #ece6d4; border-radius: 8px; padding: 10px 12px; font-size: 12px; line-height: 1.8; color: var(--scoot-ink-body); }
.kb-evidence > b { color: var(--scoot-black); }
.kb-row { display: flex; flex-wrap: wrap; align-items: baseline; gap: 8px; padding: 6px 0; border-top: 1px dashed #e6dfca; }
.kb-row:first-of-type { border-top: none; }
.revoked { color: #8a3f3f; }
h4 { margin: 20px 0 8px; }
.dim { color: var(--scoot-ink-muted); }
.radar-wrap { display: flex; justify-content: center; }
.radar { width: 420px; height: 300px; }
</style>
