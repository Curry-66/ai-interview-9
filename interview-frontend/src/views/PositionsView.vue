<template>
  <div class="page wide-page">
    <!-- 页头在外层：右栏顶部与岗位卡区顶对齐 -->
    <div class="page-head">
      <div>
        <h2 class="marker-title">选择目标岗位</h2>
      </div>
    </div>
    <div class="layout-two">
      <div class="main-col">
        <el-alert v-if="!aiOk" type="error" :closable="false"
          title="AI 服务暂不可用，暂无法发起新面试（进行中的会话可在历史列表恢复）" class="mb" />

        <!-- 搜索：岗位多了之后按名称/考察点过滤 -->
        <el-input v-model="keyword" class="search" size="large" clearable placeholder="搜索岗位名称或考察点">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <p class="count-note" v-if="positions.length">
          {{ keyword ? `匹配到 ${filtered.length} / ${positions.length} 个岗位` : `共 ${positions.length} 个岗位` }}
        </p>

        <!-- 横向岗位卡：一行一岗，信息左、动作右 -->
        <div class="cards">
          <el-card v-for="p in filtered" :key="p.id" class="pos-card" :class="{ off: !p.enabled || !p.aiAvailable }">
            <div class="pos-row">
              <div class="pos-info">
                <h3>{{ p.name }}</h3>
                <p class="desc">{{ p.description }}</p>
                <div class="tags">
                  <el-tag>题库 {{ p.questionCount }} 题</el-tag>
                  <el-tag type="success">知识库 {{ p.kbCount }} 条</el-tag>
                  <el-tag v-if="jdMap[p.id]?.hasJd" type="warning">JD 定向可用</el-tag>
                  <el-tag v-if="!p.enabled" type="warning">已停用</el-tag>
                </div>
              </div>
              <div class="pos-action">
                <el-button type="primary" :disabled="!p.enabled || !p.aiAvailable" @click="openMode(p)">
                  开始模拟面试
                </el-button>
                <p v-if="!p.enabled" class="card-note">岗位已停用，管理员开放后才能练</p>
                <p v-else-if="!p.aiAvailable" class="card-note">AI 服务暂停，暂时开不了新场次</p>
              </div>
            </div>
          </el-card>
        </div>
        <el-empty v-if="positions.length && !filtered.length"
          :description="`没有匹配「${keyword}」的岗位，换个关键词试试`" />
      </div>

      <!-- 右栏信息位：随页面变化的活数据，不是装饰 -->
      <aside class="rail">
        <div class="rail-quota">
          <div class="rail-label">今日剩余场次</div>
          <div class="rail-big">{{ quota.remaining ?? '—' }} <span class="rail-sub">/ {{ quota.limit ?? '—' }}</span></div>
          <div class="rail-bar">
            <div class="rail-bar-fill" :style="{ width: quotaPct + '%' }"></div>
          </div>
        </div>

        <div class="rail-card">
          <div class="rail-title">最近练习</div>
          <div v-if="recent.length" class="recent-list">
            <div v-for="s in recent" :key="s.id" class="recent-row" @click="goSession(s)">
              <span class="dot" :class="dotClass(s.status)"></span>
              <span class="recent-main">
                <span class="recent-name">{{ s.positionName }}</span>
                <span class="recent-meta">{{ statusText(s.status) }}<template v-if="s.totalScore != null"> · 得分 {{ s.totalScore }}</template></span>
              </span>
            </div>
          </div>
          <p v-else class="rail-empty">还没有练习记录，先挑一个岗位开始吧。</p>
          <router-link v-if="recent.length" to="/history" class="rail-more">查看全部历史 →</router-link>
        </div>

        <div class="rail-card" v-if="monthAvg != null">
          <div class="rail-title">本月平均分</div>
          <div class="rail-big score-line">
            <span>{{ monthAvgParts.whole }}</span><span class="score-dec">.{{ monthAvgParts.decimal }}</span><span class="score-sep">/</span><span class="score-max">5<span class="score-max-dec">.0</span></span>
          </div>
        </div>
      </aside>
    </div>

    <!-- 开场前选模式：标准 5 题 / 快速 3 题 / 压力面（难题优先） -->
    <el-dialog v-model="modeOpen" width="520px" class="mode-dialog" :close-on-click-modal="false" append-to-body>
      <template #header>
        <div class="mode-head">
          <h3>选择面试模式</h3>
          <p>{{ modeTarget?.name }} · 进入面试后模式不可更改</p>
          <p v-if="jdKeywords.length" class="jd-hint">JD 关键词：{{ jdKeywords.join(' · ') }}</p>
        </div>
      </template>
      <div class="mode-list" role="radiogroup" aria-label="面试模式">
        <button
          v-for="m in MODES" :key="m.value" type="button" class="mode-item"
          :class="{ on: mode === m.value }" role="radio" :aria-checked="mode === m.value" @click="mode = m.value"
        >
          <span class="mode-radio"></span>
          <span class="mode-main">
            <span class="mode-name">{{ m.label }}<span class="mode-tag">{{ m.tag }}</span></span>
            <span class="mode-desc">{{ m.desc }}</span>
          </span>
        </button>
      </div>
      <template #footer>
        <el-button @click="modeOpen = false">取消</el-button>
        <el-button type="primary" :loading="starting" @click="confirmStart">开始面试</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, ref, computed } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Search } from '@element-plus/icons-vue'
import { apiPositions, apiCreateSession, apiHistory, apiQuota, apiPublicJd } from '../api/http'
import { ApiError, ERROR_TEXT } from '../api/error'

const router = useRouter()
const positions = ref([])
const starting = ref(false)
const modeOpen = ref(false)
const modeTarget = ref(null)
const mode = ref('STANDARD')
const MODES = [
  { value: 'STANDARD', label: '标准面试', tag: '5 题', desc: '四类题型各至少 1 题，完整复盘并生成证据化报告' },
  { value: 'QUICK', label: '快速面试', tag: '3 题', desc: '技术 / 项目 / 场景各 1 题，碎片时间快速练手' },
  { value: 'STRESS', label: '压力面', tag: '难题优先', desc: '优先抽取困难题，追问照常拉满，适合冲刺' },
  { value: 'JD_MATCH', label: 'JD 定向组卷', tag: 'JD 匹配', desc: '按岗位 JD 关键词加权抽题，聚焦岗位真实要求（需管理员先录入 JD）' },
]
const jdMap = ref({})
const jdKeywords = computed(() => (jdMap.value[modeTarget.value?.id]?.keywords || []).slice(0, 8).map(k => k.keyword))
const quota = ref({})
const history = ref([])
const keyword = ref('')
const aiOk = computed(() => positions.value.every(p => p.aiAvailable))

/* 搜索：名称 + 考察点说明，不区分大小写 */
const filtered = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return positions.value
  return positions.value.filter(p =>
    p.name.toLowerCase().includes(kw) || (p.description || '').toLowerCase().includes(kw))
})

onMounted(() => {
  loadPositions()
  loadRail()
})

async function loadPositions() {
  try {
    positions.value = await apiPositions()
    for (const p of positions.value) {
      try { jdMap.value[p.id] = await apiPublicJd(p.id) } catch { /* JD 不可用时静默降级 */ }
    }
  } catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
}

/** 右栏数据拿不到不拦主内容——静默降级成空态 */
async function loadRail() {
  try { quota.value = await apiQuota() } catch { /* 忽略 */ }
  try { history.value = await apiHistory() } catch { /* 忽略 */ }
}

const quotaPct = computed(() => {
  if (!quota.value.limit) return 0
  return Math.round(((quota.value.limit - (quota.value.remaining ?? 0)) / quota.value.limit) * 100)
})

const recent = computed(() => history.value.slice(0, 3))

/** 本月已完成场次的平均分（前端聚合即可，历史列表本身就带 totalScore） */
const monthStat = computed(() => {
  const ym = new Date().toISOString().slice(0, 10).slice(0, 7)
  const scores = history.value
    .filter(s => s.status === 'COMPLETED' && s.totalScore != null && String(s.startedAt || '').startsWith(ym))
    .map(s => Number(s.totalScore))
  if (!scores.length) return null
  return { avg: (scores.reduce((a, b) => a + b, 0) / scores.length).toFixed(1) }
})
const monthAvg = computed(() => monthStat.value?.avg ?? null)
const monthAvgParts = computed(() => {
  if (monthAvg.value == null) return null
  const [whole, decimal = '0'] = String(monthAvg.value).split('.')
  return { whole, decimal }
})

const dotClass = (s) => ({ COMPLETED: 'ok', IN_PROGRESS: 'run', PENDING_REPORT: 'wait', ABANDONED: 'gone' }[s] || 'gone')
const statusText = (s) => ({ IN_PROGRESS: '进行中', PENDING_REPORT: '待生成报告', COMPLETED: '已完成', ABANDONED: '已放弃' }[s] || s)

function goSession(s) {
  if (s.status === 'IN_PROGRESS') router.push(`/interview/${s.id}`)
  else if (s.status === 'COMPLETED') router.push(`/report/${s.id}`)
  else router.push('/history')
}

function openMode(p) {
  modeTarget.value = p
  mode.value = 'STANDARD'
  modeOpen.value = true
}

async function confirmStart() {
  if (!modeTarget.value) return
  starting.value = true
  try {
    // 201 新建 / 200 防双击返回已有会话——两种都直接进入面试页
    const s = await apiCreateSession({ positionId: modeTarget.value.id, mode: mode.value })
    modeOpen.value = false
    router.push(`/interview/${s.id}`)
  } catch (e) {
    if (e instanceof ApiError) {
      if (e.code === 'SESSION_EXISTS') {
        modeOpen.value = false
        ElMessage.warning(ERROR_TEXT.SESSION_EXISTS)
        router.push('/history')
      } else {
        ElMessage.error(ERROR_TEXT[e.code] || e.message)
      }
    }
  } finally { starting.value = false }
}
</script>

<style scoped>
/* 搜索与计数 */
.search { max-width: 460px; }
.count-note { margin: 10px 2px 0; font-size: 12px; color: var(--scoot-ink-muted); font-variant-numeric: tabular-nums; }
.mb { margin-bottom: 16px; }

/* 横向岗位卡：一行一岗，信息左、动作右；7+ 岗位时扫读效率远高于等宽网格 */
.cards { display: flex; flex-direction: column; gap: 12px; margin-top: 12px; }
.pos-card { transition: border-color 0.15s, background-color 0.15s; border-top: 2px solid transparent; }
.pos-card:hover {
  background: #FBFAF5;
  border-color: var(--scoot-line-mid);
}
.pos-row { display: flex; align-items: center; gap: 20px; }
.pos-info { flex: 1; min-width: 0; }
.pos-card h3 { margin: 0 0 6px; font-size: 15px; }
.desc { color: #606266; font-size: 13px; line-height: 1.6; margin: 0 0 10px; }
.tags { display: flex; gap: 8px; flex-wrap: wrap; }
.pos-action { flex-shrink: 0; text-align: center; }
.pos-action .el-button { min-width: 132px; }
/* 不可用不再整卡压暗：opacity .65 会把正文对比度砍到 2.6:1，看着像页面没渲染完。 */
.pos-card.off { background: #FBFAF7; }
.pos-card.off:hover {
  background: #FBFAF7;
  border-color: var(--el-card-border-color);
  cursor: default;
}
.card-note { margin: 8px 0 0; font-size: 12px; line-height: 1.5; color: var(--scoot-ink-body); }

/* 面试模式选择弹层：黑白黄同一套语言，选项卡整行可点 */
.mode-head h3 { margin: 0; font-size: 18px; font-weight: 600; color: var(--scoot-black); }
.mode-head p { margin: 6px 0 0; font-size: 12px; color: var(--scoot-ink-muted); }
.mode-head .jd-hint { color: var(--scoot-ink-body); }
.mode-list { display: flex; flex-direction: column; gap: 10px; }
.mode-item {
  display: flex; align-items: flex-start; gap: 12px; width: 100%; text-align: left;
  padding: 14px 14px; border: 1px solid var(--scoot-line-mid); border-radius: 12px;
  background: #fff; cursor: pointer; font: inherit; color: inherit;
  transition: border-color 0.15s, background 0.15s;
}
.mode-item:hover { border-color: #c9c6ba; }
.mode-item.on { border-color: var(--scoot-black); background: #FBFAF5; }
.mode-radio {
  flex: none; width: 16px; height: 16px; margin-top: 2px; border-radius: 50%;
  border: 1.5px solid #b9b7ae; position: relative; box-sizing: border-box;
}
.mode-item.on .mode-radio { border-color: var(--scoot-black); background: var(--scoot-yellow); }
.mode-main { display: flex; flex-direction: column; gap: 4px; min-width: 0; }
.mode-name { font-size: 14px; font-weight: 600; color: var(--scoot-black); display: flex; align-items: center; gap: 8px; }
.mode-tag {
  font-size: 11px; font-weight: 500; padding: 1px 7px; border-radius: 4px;
  background: #F2F0E7; border: 1px solid #DED9C8; color: var(--scoot-ink-strong);
}
.mode-desc { font-size: 12.5px; line-height: 1.5; color: var(--scoot-ink-body); }

/* 本月平均分：整数位为主，小数位与满分分母收小一档，读成「当前分数/5.0」 */
.score-line { display: flex; align-items: baseline; white-space: nowrap; }
.score-dec { font-size: 16px; font-weight: 600; }
.score-sep { margin: 0 2px; font-size: 16px; font-weight: 400; color: var(--scoot-ink-muted); }
.score-max { font-size: 16px; font-weight: 500; color: var(--scoot-ink-body); }
.score-max-dec { font-size: 12px; }

/* 窄屏横向卡改纵向堆叠，动作区换到信息下方 */
@media (max-width: 640px) {
  .pos-row { flex-direction: column; align-items: stretch; gap: 14px; }
  .pos-action { text-align: left; }
  .pos-action .el-button { width: 100%; }
}
</style>
