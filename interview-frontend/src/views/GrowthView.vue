<template>
  <div class="page wide-page">
    <!-- 页头在外层：右栏顶部与图表卡片顶对齐 -->
    <div class="page-head">
      <div>
        <h2><span class="marker-title">能力成长曲线</span></h2>
      </div>
    </div>

    <div class="layout-two">
      <div class="main-col">
        <el-card v-for="(line, idx) in lines" :key="line.positionId" class="mb chart-card">
          <h3>{{ line.positionName }}</h3>
          <svg :data-idx="idx" :viewBox="`0 0 ${wOf(idx)} ${h}`" class="chart">
            <line x1="30" :y1="h - 24" :x2="wOf(idx) - 10" :y2="h - 24" stroke="var(--scoot-line-soft)" />
            <line x1="30" y1="10" x2="30" :y2="h - 24" stroke="var(--scoot-line-soft)" />
            <text v-for="g in 5" :key="g" x="8" :y="yOf(g)" font-size="10" fill="var(--scoot-ink-muted)">{{ g }}</text>
            <polyline class="chart-line" pathLength="1" :points="pointsOf(idx, line.points)" fill="none" stroke="var(--scoot-black)" stroke-width="2" />
            <circle class="chart-dot" v-for="(p, i) in line.points" :key="i" :cx="xOf(idx, i, line.points.length)" :cy="yOf(p.totalScore)" r="4" fill="var(--scoot-yellow)" stroke="var(--scoot-black)" stroke-width="1.5" />
            <text class="chart-dot" v-for="(p, i) in line.points" :key="'t' + i" :cx="xOf(idx, i, line.points.length)" :y="yOf(p.totalScore) - 8"
                  font-size="10" text-anchor="middle" fill="var(--scoot-ink-strong)">{{ p.totalScore }}</text>
          </svg>
          <el-table :data="line.points" size="small">
            <el-table-column label="完成时间" width="160">
              <template #default="{ row }">{{ fmt(row.finishedAt) }}</template>
            </el-table-column>
            <el-table-column prop="totalScore" label="总分" width="90" align="center" />
            <el-table-column prop="answeredCount" label="计分题数" width="100" align="center" />
            <el-table-column label="操作">
              <template #default="{ row }">
                <el-button size="small" @click="$router.push(`/report/${row.sessionId}`)">查看报告</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
        <el-empty v-if="!lines.length" description="暂无已完成的面试场次，先去练一场吧" />
      </div>

      <!-- 右栏信息位：从成长数据聚合出的活数据 -->
      <aside class="rail" v-if="lines.length">
        <div class="rail-card" v-if="best">
          <div class="rail-title">最佳单场</div>
          <div class="rail-big">{{ best.totalScore }} <span class="rail-sub">/ 5</span></div>
          <div class="rail-hint">{{ best.positionName }} · {{ fmt(best.finishedAt) }}</div>
        </div>

        <div class="rail-card" v-if="progress">
          <div class="rail-title">{{ progress.positionName }} 进步幅度</div>
          <div class="rail-big" :class="{ 'rail-up': progress.delta > 0, 'rail-down': progress.delta < 0 }">
            {{ progress.delta > 0 ? '+' : '' }}{{ progress.delta.toFixed(1) }}
          </div>
          <div class="rail-hint">首练 {{ progress.first }} 分 → 最近 {{ progress.last }} 分（共 {{ progress.count }} 场）</div>
        </div>

        <div class="rail-card" v-if="weakest">
          <div class="rail-title">薄弱岗位</div>
          <div class="rail-big">{{ weakest.avg }}</div>
          <div class="rail-hint">{{ weakest.positionName }} 平均 {{ weakest.avg }} 分，可以多练几次</div>
        </div>
      </aside>
    </div>
  </div>
</template>

<script setup>
import { onMounted, onBeforeUnmount, ref, computed, nextTick } from 'vue'
import { ElMessage } from 'element-plus'
import { apiGrowth } from '../api/http'
import { ApiError } from '../api/error'

const lines = ref([])
const h = 240
/* 每条线自己的画布宽度：ResizeObserver 同步实际渲染宽，
   viewBox = 实际宽 → scale 恒为 1，字号圆点不缩放 */
const widths = ref({})
const wOf = (idx) => widths.value[idx] || 640
let ro = null

onMounted(async () => {
  try { lines.value = await apiGrowth() }
  catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
  await nextTick()
  ro = new ResizeObserver(entries => {
    const next = { ...widths.value }
    for (const e of entries) next[e.target.dataset.idx] = Math.round(e.target.clientWidth)
    widths.value = next
  })
  document.querySelectorAll('svg.chart').forEach(el => ro.observe(el))
})
onBeforeUnmount(() => ro?.disconnect())

const yOf = (score) => h - 24 - ((score - 1) / 4) * (h - 44)
const xOf = (idx, i, n) => 30 + (n === 1 ? (wOf(idx) - 60) / 2 : (i / (n - 1)) * (wOf(idx) - 60))
const pointsOf = (idx, pts) => pts.map((p, i) => `${xOf(idx, i, pts.length)},${yOf(p.totalScore)}`).join(' ')
const fmt = (t) => (t || '').slice(0, 16).replace('T', ' ')

/* ---- 右栏聚合：全部由 lines 派生 ---- */
const best = computed(() => {
  const all = lines.value.flatMap(l => l.points.map(p => ({ ...p, positionName: l.positionName })))
  return all.length ? all.reduce((a, b) => (Number(b.totalScore) > Number(a.totalScore) ? b : a)) : null
})

/** 场次最多的岗位线：首练 vs 最近 */
const progress = computed(() => {
  const line = [...lines.value].sort((a, b) => b.points.length - a.points.length)[0]
  if (!line || line.points.length < 2) return null
  const first = Number(line.points[0].totalScore)
  const last = Number(line.points[line.points.length - 1].totalScore)
  return { positionName: line.positionName, first, last, delta: last - first, count: line.points.length }
})

/** 平均分最低的岗位线 */
const weakest = computed(() => {
  const withAvg = lines.value
    .filter(l => l.points.length)
    .map(l => ({
      positionName: l.positionName,
      avg: (l.points.reduce((s, p) => s + Number(p.totalScore), 0) / l.points.length).toFixed(1),
    }))
  return withAvg.length ? withAvg.reduce((a, b) => (Number(b.avg) < Number(a.avg) ? b : a)) : null
})
</script>

<style scoped>
.mb { margin-bottom: 16px; }
.chart-card { break-inside: avoid; }
/* 高度固定 240（比原 180 更高，页面往下撑）；viewBox 宽度由 ResizeObserver
   同步成实际渲染宽度，scale 恒为 1——文字/圆点不缩放，不会出现等比放大的丑态 */
.chart { width: 100%; height: 240px; display: block; }
/* 折线绘制：pathLength=1 归一化后描边 0→1，数据点在线画完后浮现 */
.chart-line { stroke-dasharray: 1; stroke-dashoffset: 1; animation: draw-line 0.7s ease-out 0.15s forwards; }
.chart-dot { opacity: 0; animation: dot-in 0.25s ease-out 0.8s forwards; }
@keyframes draw-line { to { stroke-dashoffset: 0; } }
@keyframes dot-in { to { opacity: 1; } }
.chart-card h3 { margin: 0 0 8px; }
.rail-up { color: var(--scoot-ok-text); }
.rail-down { color: #c0392b; }
</style>
