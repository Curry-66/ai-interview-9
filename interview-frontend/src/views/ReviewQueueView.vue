<template>
  <div class="page wide-page">
    <div class="page-head">
      <div>
        <h2><span class="marker-title">错题复习队列</span></h2>
        <p class="sub">把报告里的弱题按 1→3→7→15→30 天排期；到期优先换一道同能力、不同业务背景的陌生变式题复答</p>
      </div>
      <div class="head-actions">
        <el-select v-model="statusFilter" placeholder="全部条目" size="default" style="width: 128px" @change="load">
          <el-option label="全部条目" value="" />
          <el-option label="待复习" value="DUE" />
          <el-option label="已掌握" value="MASTERED" />
        </el-select>
        <el-button type="primary" :loading="importing" @click="importWeak">从错题本导入</el-button>
      </div>
    </div>

    <div class="main-col">
      <el-card class="mb stat-card">
        <div class="stat-grid">
          <div class="stat"><b>{{ rows.length }}</b><span>当前列表</span></div>
          <div class="stat"><b>{{ dueCount }}</b><span>已到期</span></div>
          <div class="stat"><b>{{ masteredCount }}</b><span>已掌握</span></div>
          <div class="stat"><b>{{ totalReviews }}</b><span>累计复习</span></div>
        </div>
      </el-card>

      <el-card v-for="r in rows" :key="r.id" class="mb review-card">
        <div class="review-row">
          <div class="review-main">
            <div class="review-stem">{{ r.stemSnapshot }}</div>
            <div class="review-meta">
              <span class="review-status" :class="r.status === 'MASTERED' ? 'is-done' : (r.due ? 'is-due' : 'is-idle')">
                {{ r.status === 'MASTERED' ? '已掌握' : (r.due ? '待复习' : '未到期') }}
              </span>
              <span>{{ CAT_TEXT[r.category] || r.category }}</span>
              <span v-if="r.lastScore != null">得分 {{ r.lastScore }}</span>
              <span>复习 {{ r.reviewCount || 0 }} 次 · 间隔 {{ r.intervalDays || 1 }} 天</span>
              <span>下次 {{ fmt(r.dueAt) }}</span>
              <span v-if="r.competencyCode">{{ r.competencyName || r.competencyCode }} · 可用变式 {{ r.variantCount || 0 }} 道</span>
            </div>
          </div>
          <div class="review-actions">
            <el-button v-if="r.variantAvailable" size="small" type="primary" :loading="busy === `${r.id}-variant`" @click="drill(r, true)">变式复答</el-button>
            <el-button size="small" :type="r.variantAvailable ? 'default' : 'primary'" :loading="busy === `${r.id}-drill`" @click="drill(r, false)">同分类加练</el-button>
            <el-button size="small" :disabled="r.status === 'MASTERED'" :loading="busy === `${r.id}-master`" @click="master(r)">标记掌握</el-button>
            <el-button size="small" link :disabled="r.status === 'MASTERED'" :loading="busy === `${r.id}-defer`" @click="defer(r)">延后 1 天</el-button>
          </div>
        </div>
      </el-card>

      <el-empty v-if="!rows.length && !loading" description="队列为空——先完成一场面试，再从错题本把弱题导入" :image-size="80" />
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  apiReviewQueue, apiImportWeaknesses, apiReviewMaster, apiReviewDefer, apiReviewDrill
} from '../api/http'
import { ApiError } from '../api/error'

const router = useRouter()
const rows = ref([])
const statusFilter = ref('')
const loading = ref(true)
const importing = ref(false)
const busy = ref('')

const CAT_TEXT = { TECH: '技术', PROJECT: '项目', SCENARIO: '场景', BEHAVIOR: '行为' }
const dueCount = computed(() => rows.value.filter(r => r.due).length)
const masteredCount = computed(() => rows.value.filter(r => r.status === 'MASTERED').length)
const totalReviews = computed(() => rows.value.reduce((a, r) => a + (r.reviewCount || 0), 0))
const fmt = (t) => (t || '').slice(0, 16).replace('T', ' ')

async function load() {
  loading.value = true
  try {
    rows.value = await apiReviewQueue(statusFilter.value ? { status: statusFilter.value } : {})
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

async function importWeak() {
  importing.value = true
  try {
    const res = await apiImportWeaknesses()
    ElMessage.success(`导入 ${res.imported} 道弱题${res.skipped ? `，跳过 ${res.skipped} 道已入队` : ''}`)
    await load()
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  } finally {
    importing.value = false
  }
}

async function master(r) {
  busy.value = `${r.id}-master`
  try {
    const res = await apiReviewMaster(r.id)
    ElMessage.success(res.status === 'MASTERED' ? '已掌握，移出到期队列' : `掌握成功，${res.intervalDays} 天后再复习`)
    await load()
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  } finally { busy.value = '' }
}

async function defer(r) {
  busy.value = `${r.id}-defer`
  try {
    await apiReviewDefer(r.id, { days: 1 })
    ElMessage.info('已延后 1 天')
    await load()
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  } finally { busy.value = '' }
}

async function drill(r, variant) {
  busy.value = `${r.id}-${variant ? 'variant' : 'drill'}`
  try {
    const s = await apiReviewDrill(r.id, variant)
    const query = {}
    if (variant && r.sourceSessionId && r.competencyCode && r.questionId) {
      Object.assign(query, {
        transfer: '1', positionId: r.positionId, firstSessionId: r.sourceSessionId,
        firstQuestionId: r.questionId, competencyCode: r.competencyCode
      })
    }
    router.push({ path: `/interview/${s.id}`, query })
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  } finally { busy.value = '' }
}

onMounted(load)
</script>

<style scoped>
.mb { margin-bottom: 16px; }
.sub { margin: 6px 0 0; font-size: 13px; color: var(--scoot-ink-body); }
.head-actions { display: flex; align-items: center; gap: 10px; flex: none; }
/* 页头操作区在右侧与副标题底部对齐，正常流布局不遮挡文字 */
.page-head { align-items: flex-end; }
.stat-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 12px; }
.stat { text-align: center; padding: 8px 4px; }
.stat + .stat { border-left: 1px solid #E9E6DA; }
.stat b { display: block; font-size: 24px; font-weight: 600; font-variant-numeric: tabular-nums; color: var(--scoot-black); }
.stat span { font-size: 12px; color: var(--scoot-ink-body); }
.review-row { display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.review-main { min-width: 0; flex: 1; }
.review-stem { font-size: 14px; font-weight: 600; color: var(--scoot-black); line-height: 1.5; }
.review-meta { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-top: 8px; font-size: 12px; color: var(--scoot-ink-body); }
.review-status { display: inline-flex; align-items: center; gap: 6px; font-weight: 600; white-space: nowrap; }
.review-status::before { content: ''; width: 6px; height: 6px; border-radius: 50%; background: currentColor; }
.review-status.is-done { color: var(--scoot-ok-text); }
.review-status.is-due { color: var(--scoot-warn-text); }
.review-status.is-idle { color: var(--scoot-ink-body); }
.review-actions { display: flex; align-items: center; gap: 8px; flex: none; }
@media (max-width: 900px) { .stat-grid { grid-template-columns: repeat(2, 1fr); } }
@media (max-width: 640px) {
  .review-row { flex-direction: column; align-items: flex-start; }
  .review-actions { flex-wrap: wrap; }
  .head-actions { flex-wrap: wrap; }
  .page-head { align-items: flex-start; flex-wrap: wrap; }
}
</style>
