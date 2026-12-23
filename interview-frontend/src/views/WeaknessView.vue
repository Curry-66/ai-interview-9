<template>
  <div class="page wide-page">
    <div class="page-head">
      <div>
        <h2><span class="marker-title">错题本</span></h2>
      </div>
    </div>

    <div class="main-col">
        <!-- 薄弱维度排行（最弱在前） -->
        <el-card class="mb">
          <h3>薄弱维度</h3>
          <template v-if="dimensions.length">
            <div class="dim-row" v-for="d in dimensions" :key="d.dim">
              <div class="dim-name">{{ d.label }}</div>
              <div class="dim-track">
                <div class="dim-bar" :style="{ width: barWidth(d.avg) }" :class="{ 'dim-worst': d === worstDim }"></div>
              </div>
              <div class="dim-avg">{{ d.avg.toFixed(1) }}</div>
              <div class="dim-count">{{ d.count }} 次</div>
            </div>
          </template>
          <el-empty v-else description="暂无已完成报告的维度评分" :image-size="72" />
        </el-card>

        <!-- 错题列表 -->
        <el-card class="mb">
          <h3>错题清单</h3>
          <template v-if="weakQuestions.length">
            <div class="q-item" v-for="(q, i) in weakQuestions" :key="`${q.sessionId}-${q.questionIndex}-${i}`">
              <div class="q-score" :class="{ 'q-score-low': q.score <= 1 }">{{ q.score }}</div>
              <div class="q-main">
                <div class="q-meta">
                  <span class="q-tag">{{ catLabel(q.category) }}</span>
                  <span class="q-tag" :class="`diff-${(q.difficulty || '').toLowerCase()}`">{{ diffLabel(q.difficulty) }}</span>
                  <span class="q-pos">{{ q.positionName }} · {{ fmt(q.startedAt) }} · 第 {{ q.questionIndex }} 题</span>
                </div>
                <div class="q-stem">{{ q.stem || '（题干快照缺失）' }}</div>
                <div class="q-comment" v-if="q.comment">{{ q.comment }}</div>
              </div>
              <div class="q-action">
                <el-button size="small" plain @click="$router.push(`/report/${q.sessionId}`)">查看报告</el-button>
                <el-button size="small" plain :disabled="!q.questionId" @click="favorite(q)">收藏</el-button>
                <el-button
                  size="small" type="primary" :disabled="!q.category || !q.positionId"
                  :loading="startingKey === `${q.sessionId}-${q.questionIndex}`" @click="startSpecial(q)"
                >专项加练</el-button>
              </div>
            </div>
          </template>
          <el-empty v-else description="还没有错题——保持这个状态，或先去完成一场面试" :image-size="72" />
        </el-card>
    </div>
  </div>
</template>

<script setup>
import { computed, ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { apiWeaknesses, apiCreateSession, apiAddFavorite } from '../api/http'
import { ApiError, ERROR_TEXT } from '../api/error'

const router = useRouter()
const startingKey = ref('')

/* 专项加练：按这道错题的题型分类开一场 SPECIAL 场次（只抽同类题） */
async function startSpecial(q) {
  if (!q.positionId || !q.category) return
  const key = `${q.sessionId}-${q.questionIndex}`
  startingKey.value = key
  try {
    const s = await apiCreateSession({ positionId: q.positionId, mode: 'SPECIAL', focusCategory: q.category })
    router.push(`/interview/${s.id}`)
  } catch (e) {
    if (e instanceof ApiError) {
      if (e.code === 'SESSION_EXISTS') {
        ElMessage.warning(ERROR_TEXT.SESSION_EXISTS)
        router.push('/history')
      } else {
        ElMessage.error(ERROR_TEXT[e.code] || e.message)
      }
    }
  } finally {
    if (startingKey.value === key) startingKey.value = ''
  }
}

async function favorite(q) {
  if (!q.questionId) return
  try {
    await apiAddFavorite({ questionId: q.questionId, note: `错题 · ${q.score ?? ''} 分` })
    ElMessage.success('已加入收藏夹，可在「我的套卷」中组卷')
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  }
}

const CATS = { TECH: '技术', PROJECT: '项目', SCENARIO: '场景', BEHAVIOR: '行为' }
const DIFFS = { EASY: '简单', MEDIUM: '中等', HARD: '困难' }

const weakQuestions = ref([])
const dimensions = ref([])

onMounted(async () => {
  try {
    const data = await apiWeaknesses()
    weakQuestions.value = data.weakQuestions || []
    dimensions.value = data.dimensions || []
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  }
})

const barWidth = (avg) => `${Math.max(4, (avg / 5) * 100)}%`
/* 后端已按均值升序，最弱排第一 */
const worstDim = computed(() => dimensions.value[0] || null)

const catLabel = (c) => CATS[c] || c || '—'
const diffLabel = (d) => DIFFS[d] || d || '—'
const fmt = (t) => (t || '').slice(0, 16).replace('T', ' ')
</script>

<style scoped>
.mb { margin-bottom: 16px; }
.mb h3 { margin: 0 0 12px; }

/* 薄弱维度排行 */
.dim-row { display: flex; align-items: center; gap: 12px; padding: 8px 0; }
.dim-row + .dim-row { border-top: 1px solid #E9E6DA; }
.dim-name { width: 76px; flex: none; font-size: 13px; font-weight: 600; }
.dim-track { flex: 1; height: 10px; background: #E9E6DA; border-radius: 5px; overflow: hidden; }
.dim-bar { height: 100%; background: var(--scoot-black); border-radius: 5px; }
.dim-worst { background: #c9a900; }
.dim-avg { width: 36px; flex: none; font-size: 14px; font-weight: 600; font-variant-numeric: tabular-nums; text-align: right; }
.dim-count { width: 40px; flex: none; font-size: 12px; color: var(--scoot-ink-muted); text-align: right; }

/* 错题条目 */
.q-item { display: flex; gap: 14px; padding: 14px 0; align-items: flex-start; }
.q-item + .q-item { border-top: 1px solid #E9E6DA; }
.q-score {
  flex: none; width: 34px; height: 34px; border-radius: 8px;
  background: var(--scoot-yellow); color: var(--scoot-black);
  display: flex; align-items: center; justify-content: center;
  font-size: 16px; font-weight: 600; font-variant-numeric: tabular-nums;
}
.q-score-low { background: var(--scoot-black); color: var(--scoot-yellow); }
.q-main { flex: 1; min-width: 0; }
.q-meta { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-bottom: 6px; }
.q-tag {
  font-size: 11px; font-weight: 600; padding: 1px 8px;
  border: 1px solid var(--scoot-line-mid); border-radius: 999px; color: var(--scoot-ink-strong);
}
.diff-easy { border-color: #b5d6b0; color: var(--scoot-ok-text); }
.diff-medium { border-color: #e3cf96; color: var(--scoot-warn-text); }
.diff-hard { border-color: #e0b4ae; color: #b04a3a; }
.q-pos { font-size: 12px; color: var(--scoot-ink-muted); }
.q-stem { font-size: 13.5px; line-height: 1.55; color: var(--scoot-black); }
.q-comment {
  margin-top: 6px; font-size: 12.5px; line-height: 1.5; color: var(--scoot-ink-body);
  padding-left: 10px; border-left: 3px solid var(--scoot-yellow);
}
.q-action { flex: none; display: flex; flex-direction: column; gap: 8px; align-items: flex-end; }
.q-action :deep(.el-button) { margin-left: 0; }

@media (max-width: 640px) {
  .q-item { flex-direction: column; }
  .q-action { margin-left: 48px; flex-direction: row; align-items: center; }
}
</style>
