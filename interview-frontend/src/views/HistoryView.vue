<template>
  <div class="page wide-page">
    <!-- 页头在外层：右栏顶部才能与下方主列内容顶对齐 -->
    <div class="page-head">
      <div>
        <h2><span class="marker-title">历史练习</span></h2>
      </div>
    </div>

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
            <el-table-column prop="positionName" label="岗位" min-width="176" show-overflow-tooltip>
              <template #default="{ row }">
                <span class="pos-cell">
                  <span class="pos-name">{{ row.positionName }}</span>
                  <span v-if="modeText(row)" class="mode-tag">{{ modeText(row) }}</span>
                </span>
              </template>
            </el-table-column>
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
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { apiHistory, apiCreateSession, apiDeleteSession, apiClearHistory } from '../api/http'
import { ApiError, ERROR_TEXT } from '../api/error'

const router = useRouter()
const list = ref([])

/* 面试模式标签：标准不标，其余在岗位名后跟一枚小标签 */
const CAT_TEXT = { TECH: '技术', PROJECT: '项目', SCENARIO: '场景', BEHAVIOR: '行为' }
const MODE_TEXT = { QUICK: '快速 3 题', STRESS: '压力面', PAPER: '自建套卷', JD_MATCH: 'JD 定向组卷' }
const modeText = (row) => {
  if (row.mode === 'SPECIAL') return `专项加练·${CAT_TEXT[row.focusCategory] || row.focusCategory || ''}`
  return MODE_TEXT[row.mode] || ''
}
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

async function again(row) {
  try {
    await apiCreateSession({
      positionId: row.positionId,
      mode: row.mode || 'STANDARD',
      focusCategory: row.focusCategory || undefined,
      paperId: row.paperId || undefined,
    })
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
.pos-cell { display: inline-flex; align-items: center; gap: 6px; max-width: 100%; min-width: 0; }
.pos-name { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.mode-tag {
  flex: none; font-size: 11px; line-height: 18px; padding: 0 6px; border-radius: 4px;
  border: 1px solid var(--scoot-line-mid); color: var(--scoot-ink-body); background: #FAF9F4; white-space: nowrap;
}
/* 状态标签定宽：状态文案长短不一（已完成 / 待生成报告），
   纯居中会让每行的左右边缘错开；定宽后每行标签两边都在同一条线上 */
.status-tag { min-width: 84px; justify-content: center; }
/* 表格占满主列宽度：岗位列吸收剩余空间，操作列固定宽不拉伸，
   窄屏时整体横向滚动，岗位列不会被压成竖排、按钮列也不会被挤扁 */
.table-scroll { overflow-x: auto; }
.table-scroll .history-table { min-width: 852px; }
</style>
