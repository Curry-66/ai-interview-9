<template>
  <div class="page wide-page">
    <div class="page-head">
      <div>
        <h2><span class="marker-title">练习计划</span></h2>
      </div>
      <el-button type="primary" :loading="creating" @click="createPlan()">从最近报告生成</el-button>
    </div>

    <div class="main-col">
      <el-card class="mb stat-card">
        <div class="stat-grid">
          <div class="stat"><b>{{ stats.activePlans ?? 0 }}</b><span>进行中计划</span></div>
          <div class="stat"><b>{{ stats.completedPlans ?? 0 }}</b><span>已完成计划</span></div>
          <div class="stat"><b>{{ stats.doneTasks ?? 0 }}/{{ stats.totalTasks ?? 0 }}</b><span>完成任务</span></div>
          <div class="stat"><b>{{ stats.completionRate ?? 0 }}%</b><span>完成率</span></div>
          <div class="stat"><b>{{ stats.todayCheckins ?? 0 }}</b><span>今日打卡</span></div>
        </div>
      </el-card>

      <el-card v-for="plan in plans" :key="plan.id" class="mb plan-card">
        <div class="plan-head">
          <div class="plan-title">
            <b>{{ plan.title }}</b>
            <el-tag :type="plan.status === 'COMPLETED' ? 'success' : 'info'" size="small">
              {{ statusText(plan.status) }}
            </el-tag>
          </div>
          <div class="plan-meta">
            <span>{{ fmt(plan.createdAt) }}</span>
            <el-button link type="primary" v-if="plan.sourceSessionId" @click="$router.push(`/report/${plan.sourceSessionId}`)">
              查看来源报告
            </el-button>
            <el-button link type="danger" @click="archive(plan)">归档</el-button>
          </div>
        </div>

        <div class="task" v-for="t in plan.tasks" :key="t.id">
          <div class="task-name">
            <b>{{ t.label }}</b>
            <span class="task-dim">{{ t.dim }}</span>
          </div>
          <div class="task-track">
            <div class="task-bar" :style="{ width: progress(t) }"></div>
          </div>
          <div class="task-count">{{ t.checkinCount }}/{{ t.targetCheckins }} 次</div>
          <div class="task-score">{{ t.currentScore }} → {{ t.targetScore }}</div>
          <el-button
            size="small"
            :type="t.status === 'DONE' ? 'info' : 'primary'"
            :disabled="t.status === 'DONE'"
            :loading="checking === `${plan.id}-${t.id}`"
            @click="checkIn(plan, t)"
          >{{ t.status === 'DONE' ? '已完成' : '打卡' }}</el-button>
        </div>
      </el-card>

      <el-empty v-if="!plans.length && !loading" description="还没有练习计划——完成一场面试后，从报告的最弱维度生成" :image-size="80" />

      <el-card class="mb audit-card" v-if="auditLogs.length">
        <h3>最近操作记录</h3>
        <div class="audit-row" v-for="log in auditLogs" :key="log.id">
          <span class="audit-action">{{ actionText(log.action) }}</span>
          <span class="audit-target">{{ log.targetType }}{{ log.targetId ? ' #' + log.targetId : '' }}</span>
          <span class="audit-time">{{ fmt(log.createdAt) }}</span>
        </div>
      </el-card>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  apiPlans, apiPlanStats, apiCreatePlan, apiPlanCheckin, apiArchivePlan, apiAuditLog
} from '../api/http'
import { ApiError } from '../api/error'

const route = useRoute()
const plans = ref([])
const stats = ref({})
const auditLogs = ref([])
const creating = ref(false)
const checking = ref('')
const loading = ref(true)

const STATUS = { ACTIVE: '进行中', COMPLETED: '已完成', ARCHIVED: '已归档' }
const ACTIONS = {
  REGISTER: '注册', LOGIN: '登录', DEACTIVATE: '注销账号', UPDATE_PROFILE: '改资料',
  CHANGE_PASSWORD: '改密码', CREATE_SESSION: '创建会话', FINISH_SESSION: '结束面试',
  GENERATE_REPORT: '生成报告', DELETE_SESSION: '删除场次', CLEAR_HISTORY: '清空历史',
  PLAN_CREATE: '生成计划', PLAN_CHECKIN: '计划打卡', PLAN_ARCHIVE: '归档计划'
}
const statusText = (s) => STATUS[s] || s || '—'
const actionText = (a) => ACTIONS[a] || a || '—'
const fmt = (t) => (t || '').slice(0, 16).replace('T', ' ')
const progress = (t) => `${Math.min(100, Math.round(((t.checkinCount || 0) / (t.targetCheckins || 3)) * 100))}%`

async function load() {
  loading.value = true
  try {
    const [list, summary, logs] = await Promise.all([
      apiPlans(), apiPlanStats(), apiAuditLog({ page: 1, size: 5 })
    ])
    plans.value = list || []
    stats.value = summary || {}
    auditLogs.value = logs?.records || []
    // 从报告页跳过来时带 sessionId：自动锁定该报告生成计划（后端幂等）
    if (route.query.sessionId && !creating.value) {
      await createPlan(Number(route.query.sessionId))
    }
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

async function createPlan(sessionId) {
  if (creating.value) return
  creating.value = true
  try {
    const plan = await apiCreatePlan(sessionId ? { sessionId } : {})
    ElMessage.success(plan.tasks?.length ? '已按最弱维度生成计划' : '计划已存在，直接打开')
    await load()
  } catch (e) {
    if (e instanceof ApiError) {
      ElMessage.error(
        e.code === 'NO_COMPLETED_REPORT' ? '先完成一场面试，再来生成计划' :
        e.code === 'REPORT_NOT_READY' ? '这场面试的报告还没完成' : e.message
      )
    }
  } finally {
    creating.value = false
  }
}

async function checkIn(plan, task) {
  const key = `${plan.id}-${task.id}`
  checking.value = key
  try {
    const res = await apiPlanCheckin(plan.id, { taskId: task.id })
    if (res.replay) ElMessage.info('这个任务的打卡已满 3 次')
    else ElMessage.success(res.planStatus === 'COMPLETED' ? '打卡成功，计划已完成！' : '打卡成功')
    await load()
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  } finally {
    checking.value = ''
  }
}

async function archive(plan) {
  try {
    await apiArchivePlan(plan.id)
    ElMessage.success('计划已归档')
    await load()
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  }
}

onMounted(load)
</script>

<style scoped>
.mb { margin-bottom: 16px; }
.mb h3 { margin: 0 0 12px; }
.stat-grid { display: grid; grid-template-columns: repeat(5, 1fr); gap: 12px; }
.stat { text-align: center; padding: 8px 4px; }
.stat + .stat { border-left: 1px solid #E9E6DA; }
.stat b {
  display: block; font-size: 24px; font-weight: 700; font-variant-numeric: tabular-nums;
  color: var(--scoot-black);
}
.stat span { font-size: 12px; color: var(--scoot-ink-body); }

.plan-head {
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
  padding-bottom: 12px; border-bottom: 1px solid #E9E6DA;
}
.plan-title { display: flex; align-items: center; gap: 10px; min-width: 0; }
.plan-title b { font-size: 15px; font-weight: 600; }
.plan-meta {
  display: flex; align-items: center; gap: 12px; flex: none;
  font-size: 12px; color: var(--scoot-ink-body);
}
/* 时间戳与两个链接按钮同一字号、同一间距：去掉 el-button 相邻默认左外距 */
.plan-meta :deep(.el-button.is-link) {
  font-size: 12px; font-weight: 400; margin-left: 0; padding: 0;
}
.task {
  display: flex; align-items: center; gap: 14px;
  padding: 12px 0;
}
.task + .task { border-top: 1px solid #F0EEE5; }
.task-name { width: 150px; flex: none; }
.task-name b { font-size: 13px; font-weight: 600; }
.task-dim {
  display: inline-block; margin-left: 6px; font-size: 11px; color: var(--scoot-ink-muted);
}
.task-track { flex: 1; height: 8px; min-width: 60px; background: #E9E6DA; border-radius: 4px; overflow: hidden; }
.task-bar { height: 100%; background: var(--scoot-black); border-radius: 4px; transition: width .25s ease; }
.task-count { width: 56px; flex: none; text-align: right; font-size: 12px; font-variant-numeric: tabular-nums; }
.task-score { width: 90px; flex: none; text-align: right; font-size: 12px; font-variant-numeric: tabular-nums; color: var(--scoot-ink-body); }

.audit-card h3 { margin: 0 0 8px; }
.audit-row { display: flex; gap: 12px; padding: 5px 0; font-size: 12px; color: var(--scoot-ink-body); }
.audit-row + .audit-row { border-top: 1px solid #F0EEE5; }
.audit-action { width: 96px; flex: none; color: var(--scoot-ink-strong); }
.audit-target { flex: 1; }
.audit-time { font-variant-numeric: tabular-nums; }

@media (max-width: 900px) {
  .stat-grid { grid-template-columns: repeat(3, 1fr); gap: 16px 8px; }
  .task-score { display: none; }
}
@media (max-width: 640px) {
  .stat-grid { grid-template-columns: repeat(2, 1fr); }
  .plan-head { flex-direction: column; align-items: flex-start; }
  .task { flex-wrap: wrap; gap: 8px; }
  .task-name { width: 100%; }
  .task-track { flex-basis: 60%; }
  .task-count { width: auto; }
}
</style>
