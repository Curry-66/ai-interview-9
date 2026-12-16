<template>
  <div class="page wide-page">
    <div class="page-head">
      <div>
        <h2><span class="marker-title">面试回放</span></h2>
      </div>
    </div>

    <div class="layout-two">
      <div class="main-col">
        <div class="cards" v-if="replayable.length">
          <article class="rcard" v-for="s in replayable" :key="s.id">
            <div class="rcard-top">
              <span class="rcard-pos">{{ s.positionName }}</span>
              <span class="rcard-status" :class="'st-' + s.status">{{ statusText(s.status) }}</span>
            </div>
            <div class="rcard-time">{{ fmt(s.startedAt) }}</div>
            <div class="rcard-bottom">
              <div class="rcard-score" v-if="s.totalScore != null">
                {{ s.totalScore }}<span class="of"> / 5</span>
              </div>
              <div class="rcard-score muted" v-else>未评分</div>
              <el-button size="small" type="primary" @click="$router.push(`/review/${s.id}`)">开始回放</el-button>
            </div>
          </article>
        </div>
        <el-empty v-else description="还没有可以回放的练习记录，先去完成一场面试" />
      </div>

      <aside class="rail" v-if="replayable.length">
        <div class="rail-card">
          <div class="rail-title">可回放场次</div>
          <div class="rail-big">{{ replayable.length }}</div>
          <div class="rail-hint">每场都保留完整的提问与作答记录</div>
        </div>
        <div class="rail-card" v-if="latest">
          <div class="rail-title">最近一场</div>
          <div class="rail-name">{{ latest.positionName }}</div>
          <div class="rail-hint">{{ fmt(latest.startedAt) }}</div>
        </div>
        <div class="rail-card" v-if="best">
          <div class="rail-title">最高分</div>
          <div class="rail-big">{{ best.totalScore }} <span class="rail-sub">/ 5</span></div>
          <div class="rail-hint">{{ best.positionName }} · {{ fmt(best.startedAt) }}</div>
        </div>
      </aside>
    </div>
  </div>
</template>

<script setup>
import { computed, ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { apiHistory } from '../api/http'
import { ApiError } from '../api/error'

const list = ref([])

onMounted(async () => {
  try { list.value = await apiHistory() }
  catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
})

/* 已放弃的会话没有完整问答，回放没有意义 */
const replayable = computed(() => list.value.filter(s => s.status !== 'ABANDONED'))

const latest = computed(() => replayable.value[0] || null)

const best = computed(() => {
  const done = replayable.value.filter(s => s.totalScore != null)
  return done.length ? done.reduce((a, b) => (Number(b.totalScore) > Number(a.totalScore) ? b : a)) : null
})

const STATUS = { COMPLETED: '已完成', PENDING_REPORT: '待生成报告', IN_PROGRESS: '进行中' }
const statusText = (s) => STATUS[s] || s
const fmt = (t) => (t || '').slice(0, 16).replace('T', ' ')
</script>

<style scoped>
.cards { display: grid; grid-template-columns: repeat(auto-fill, minmax(272px, 1fr)); gap: 12px; }
.rcard {
  background: #fff; border: 1px solid var(--scoot-line-card); border-radius: 12px;
  padding: 16px; display: flex; flex-direction: column; gap: 8px;
  transition: border-color 0.15s, transform 0.15s;
}
.rcard:hover { border-color: #cfcbc0; transform: translateY(-2px); }
.rcard-top { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.rcard-pos { font-size: 14px; font-weight: 600; color: var(--scoot-black); }
.rcard-status { font-size: 11px; color: var(--scoot-ink-body); white-space: nowrap; }
.rcard-status.st-COMPLETED { color: var(--scoot-ok-text); }
.rcard-status.st-PENDING_REPORT { color: var(--scoot-warn-text); }
.rcard-status.st-IN_PROGRESS { color: var(--scoot-black); }
.rcard-time { font-size: 12px; color: var(--scoot-ink-muted); font-variant-numeric: tabular-nums; }
.rcard-bottom {
  display: flex; align-items: flex-end; justify-content: space-between; gap: 12px;
  margin-top: 4px; padding-top: 12px; border-top: 1px solid #F0EEE7;
}
.rcard-score { font-size: 22px; font-weight: 600; color: var(--scoot-black); font-variant-numeric: tabular-nums; line-height: 1.1; }
.rcard-score.muted { font-size: 13px; font-weight: 400; color: #a5a49d; }
.rcard-score .of { font-size: 12px; font-weight: 400; color: var(--scoot-ink-muted); }
/* 右栏里的岗位名是长文本，用常规字号而不是 26px 大数字 */
.rail-name { font-size: 15px; font-weight: 600; color: var(--scoot-black); line-height: 1.35; margin-top: 4px; }
</style>
