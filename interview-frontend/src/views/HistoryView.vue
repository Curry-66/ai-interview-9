<template>
  <div class="page wide-page">
    <!-- 页头在外层：右栏顶部才能与下方主列内容顶对齐 -->
    <div class="page-head">
      <div>
        <h2><span class="marker-title">历史练习</span></h2>
      </div>
    </div>

    <div class="layout-two">
      <div class="main-col">
        <div class="head-row">
          <span class="count-note">{{ list.length ? `共 ${list.length} 条记录` : '' }}</span>
          <el-button v-if="list.length" type="danger" plain size="small" @click="clearAll">清空全部</el-button>
        </div>

        <!-- 表格横向可滚：固定列宽总和超过主列宽度时，岗位列会被压成竖排，
             行高被撑爆、表头与内容看着就错位。给表格一个最小宽度兜底 -->
        <div class="table-scroll">
          <el-table :data="list" v-loading="loading" class="history-table">
            <el-table-column label="时间" width="150">
              <template #default="{ row }">{{ fmt(row.startedAt) }}</template>
            </el-table-column>
            <el-table-column prop="positionName" label="岗位" min-width="176" show-overflow-tooltip />
            <el-table-column label="状态" width="110" align="center">
              <template #default="{ row }">
                <el-tag :type="tagType(row.status)" class="status-tag">{{ tagText(row.status) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="总分" width="90" align="center">
              <template #default="{ row }"><span class="cell-mid">{{ row.totalScore ?? '—' }}</span></template>
            </el-table-column>
            <el-table-column label="操作" width="326">
              <template #default="{ row }">
                <!-- 固定四槽：主操作 | 回放 | 再练一次 | 删除——按钮列垂直对齐，不随状态漂移 -->
                <div class="ops">
                  <span class="slot-main">
                    <el-button v-if="row.status === 'IN_PROGRESS'" size="small" type="primary" @click="$router.push(`/interview/${row.id}`)">续答</el-button>
                    <el-button v-else-if="row.status === 'PENDING_REPORT'" size="small" type="success" @click="toReport(row)">生成报告</el-button>
                    <el-button v-else-if="row.status === 'COMPLETED'" size="small" @click="$router.push(`/report/${row.id}`)">查看报告</el-button>
                    <span v-else class="dim" title="超过 24 小时未活动，系统自动判定">已放弃</span>
                  </span>
                  <span class="slot-review">
                    <el-button v-if="row.status === 'COMPLETED' || row.status === 'PENDING_REPORT'" size="small" plain @click="$router.push(`/review/${row.id}`)">回放</el-button>
                  </span>
                  <span class="slot-again">
                    <el-button v-if="row.status !== 'ABANDONED'" size="small" plain @click="again(row)">再练一次</el-button>
                  </span>
                  <span class="slot-del">
                    <el-button size="small" type="danger" plain @click="removeOne(row)">删除</el-button>
                  </span>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </div>

      <!-- 右栏信息位：从本页数据聚合出的活数据，不是装饰 -->
      <aside class="rail">
        <div class="rail-card" v-if="list.length">
          <div class="rail-title">场次构成</div>
          <div class="mini-grid">
            <div class="mini"><div class="mini-label">已完成</div><div class="mini-num">{{ stat.completed }}</div></div>
            <div class="mini"><div class="mini-label">进行中</div><div class="mini-num">{{ stat.inProgress }}</div></div>
            <div class="mini"><div class="mini-label">待报告</div><div class="mini-num">{{ stat.pending }}</div></div>
            <div class="mini"><div class="mini-label">已放弃</div><div class="mini-num">{{ stat.abandoned }}</div></div>
          </div>
        </div>

        <div class="rail-card" v-if="best">
          <div class="rail-title">最佳单场</div>
          <div class="rail-big">{{ best.totalScore }} <span class="rail-sub">/ 5</span></div>
          <div class="rail-hint">{{ best.positionName }} · {{ fmt(best.finishedAt || best.startedAt) }}</div>
        </div>

        <div class="rail-card">
          <div class="rail-title">最近练习</div>
          <div v-if="recent.length" class="recent-list">
            <div v-for="s in recent" :key="s.id" class="recent-row" @click="goSession(s)">
              <span class="dot" :class="dotClass(s.status)"></span>
              <span class="recent-main">
                <span class="recent-name">{{ s.positionName }}</span>
                <span class="recent-meta">{{ fmt(s.startedAt) }}</span>
              </span>
            </div>
          </div>
          <p v-else class="rail-empty">还没有练习记录，去岗位页开始第一场吧。</p>
          <router-link v-if="list.length > 3" to="/positions" class="rail-more">去开一场新的 →</router-link>
        </div>
      </aside>
    </div>
  </div>
</template>

<script setup>
import { onMounted, ref, computed } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { apiHistory, apiCreateSession, apiDeleteSession, apiClearHistory } from '../api/http'
import { ApiError, ERROR_TEXT } from '../api/error'

const router = useRouter()
const list = ref([])
const loading = ref(false)

onMounted(load)
async function load() {
  loading.value = true
  try { list.value = await apiHistory() }
  catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
  finally { loading.value = false }
}

const tagType = (s) => ({ IN_PROGRESS: 'primary', PENDING_REPORT: 'warning', COMPLETED: 'success', ABANDONED: 'info' }[s])
const tagText = (s) => ({ IN_PROGRESS: '进行中', PENDING_REPORT: '待生成报告', COMPLETED: '已完成', ABANDONED: '已放弃' }[s])
const fmt = (t) => (t || '').slice(0, 16).replace('T', ' ')

/* ---- 右栏聚合，全部由 list 派生 ---- */
const stat = computed(() => ({
  completed: list.value.filter(s => s.status === 'COMPLETED').length,
  inProgress: list.value.filter(s => s.status === 'IN_PROGRESS').length,
  pending: list.value.filter(s => s.status === 'PENDING_REPORT').length,
  abandoned: list.value.filter(s => s.status === 'ABANDONED').length,
}))
const best = computed(() => {
  const done = list.value.filter(s => s.status === 'COMPLETED' && s.totalScore != null)
  return done.length ? done.reduce((a, b) => (Number(b.totalScore) > Number(a.totalScore) ? b : a)) : null
})
const recent = computed(() => list.value.slice(0, 3))

const dotClass = (s) => ({ COMPLETED: 'ok', IN_PROGRESS: 'run', PENDING_REPORT: 'wait', ABANDONED: 'gone' }[s] || 'gone')
function goSession(s) {
  if (s.status === 'IN_PROGRESS') router.push(`/interview/${s.id}`)
  else if (s.status === 'COMPLETED') router.push(`/report/${s.id}`)
}

async function again(row) {
  try {
    await apiCreateSession(row.positionId)
    router.push('/history')   // 新会话创建后刷新列表，由用户从列表进入
    ElMessage.success('已创建新场次，可在列表中看到「进行中」记录')
  } catch (e) {
    if (e instanceof ApiError) {
      ElMessage.error(ERROR_TEXT[e.code] || e.message)
      if (e.code === 'SESSION_EXISTS') router.push(`/interview/${e.details?.id || ''}`) || router.push('/history')
    }
  }
}

function toReport(row) {
  router.push(`/report/${row.id}`)   // 报告页会显示 GENERATING 并提供「手动刷新」触发生成
}

/** 删除单条：物理删除不可恢复，二次确认里写清楚 */
async function removeOne(row) {
  try {
    await ElMessageBox.confirm(
      `删除 ${fmt(row.startedAt)} 的「${row.positionName}」场次？连带作答记录与报告一起删除，不可恢复。`,
      '删除场次',
      { confirmButtonText: '确认删除', cancelButtonText: '再想想', type: 'warning' }
    )
  } catch { return }
  try {
    await apiDeleteSession(row.id)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  }
}

/** 清空本人全部历史 */
async function clearAll() {
  try {
    await ElMessageBox.confirm(
      `清空全部 ${list.value.length} 条历史？连带作答记录与报告一起删除，不可恢复。`,
      '清空历史',
      { confirmButtonText: '确认清空', cancelButtonText: '再想想', type: 'warning' }
    )
  } catch { return }
  try {
    await apiClearHistory()
    ElMessage.success('已清空')
    await load()
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  }
}
</script>

<style scoped>
.dim { color: var(--scoot-ink-muted); font-size: 12px; }
.head-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin: 0 0 10px; }
.count-note { font-size: 12px; color: var(--scoot-ink-muted); }
.ops {
  display: grid;
  grid-template-columns: 88px 58px 80px 58px;
  gap: 6px;
  align-items: center;
}
.ops :deep(.el-button) { margin-left: 0; width: 100%; }
.slot-main .dim { display: block; }
/* 状态标签定宽：状态文案长短不一（已完成 / 待生成报告），
   纯居中会让每行的左右边缘错开；定宽后每行标签两边都在同一条线上 */
.status-tag { min-width: 84px; justify-content: center; }
/* 表格占满主列宽度：岗位列吸收剩余空间，操作列固定宽不拉伸，
   窄屏时整体横向滚动，岗位列不会被压成竖排、按钮列也不会被挤扁 */
.table-scroll { overflow-x: auto; }
.table-scroll .history-table { min-width: 852px; }
</style>
