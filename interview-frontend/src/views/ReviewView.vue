<template>
  <div class="page wide-page">
    <div class="page-head">
      <div>
        <h2><span class="marker-title">面试回放</span></h2>
      </div>
    </div>

    <div v-if="detail" class="replay-list">
      <el-card v-for="item in detail.questionItems" :key="item.id" class="mb q-card">
        <div class="q-head">
          <span class="q-no">第 {{ item.questionIndex }} 题</span>
          <span class="q-tag">{{ catLabel(item.category) }}</span>
          <span class="q-tag" :class="`diff-${(item.difficulty || '').toLowerCase()}`">{{ diffLabel(item.difficulty) }}</span>
          <span class="q-state" v-if="item.status !== 'ANSWERED'">未作答</span>
        </div>
        <div class="rounds">
          <div v-for="r in item.rounds" :key="r.seq" class="round" :class="r.role === 'USER' ? 'round-me' : 'round-ai'">
            <div class="avatar" :class="r.role === 'USER' ? 'ava-me' : 'ava-ai'">{{ r.role === 'USER' ? '我' : '面' }}</div>
            <div class="bubble">
              <div class="bubble-role">{{ r.role === 'USER' ? '我的回答' : '面试官' }}<span v-if="r.role === 'INTERVIEWER' && r.seq > 1" class="follow-chip">追问 {{ Math.ceil(r.seq / 2) }}</span></div>
              <div class="bubble-text">{{ r.content }}</div>
              <div class="bubble-time" v-if="r.finalizedAt">{{ fmt(r.finalizedAt) }}</div>
            </div>
          </div>
          <p class="no-round" v-if="!item.rounds?.length">本轮没有对话记录</p>
        </div>
      </el-card>
    </div>

    <el-empty v-else-if="loaded" description="会话不存在或非本人记录" />

    <div class="back-row">
      <el-button plain size="small" @click="$router.push('/review')">← 返回回放列表</el-button>
    </div>
  </div>
</template>

<script setup>
import { computed, ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { apiSessionDetail } from '../api/http'
import { ApiError } from '../api/error'

const route = useRoute()
const detail = ref(null)
const loaded = ref(false)

onMounted(async () => {
  try {
    detail.value = await apiSessionDetail(route.params.sessionId)
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  } finally {
    loaded.value = true
  }
})

const CATS = { TECH: '技术', PROJECT: '项目', SCENARIO: '场景', BEHAVIOR: '行为' }
const DIFFS = { EASY: '简单', MEDIUM: '中等', HARD: '困难' }
const catLabel = (c) => CATS[c] || c || '—'
const diffLabel = (d) => DIFFS[d] || d || '—'
const fmt = (t) => (t || '').slice(0, 16).replace('T', ' ')
</script>

<style scoped>
.mb { margin-bottom: 16px; }
.q-card { break-inside: avoid; }
.q-head { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; }
.q-no { font-size: 13px; font-weight: 600; }
.q-tag {
  font-size: 11px; font-weight: 600; padding: 1px 8px;
  border: 1px solid var(--scoot-line-mid); border-radius: 999px; color: var(--scoot-ink-strong);
}
.diff-easy { border-color: #b5d6b0; color: var(--scoot-ok-text); }
.diff-medium { border-color: #e3cf96; color: var(--scoot-warn-text); }
.diff-hard { border-color: #e0b4ae; color: #b04a3a; }
.q-state { font-size: 12px; color: var(--scoot-ink-muted); }

.rounds { display: flex; flex-direction: column; gap: 12px; }
.round { display: flex; gap: 10px; align-items: flex-start; }
.round-me { flex-direction: row-reverse; }
.avatar {
  flex: none; width: 30px; height: 30px; border-radius: 8px;
  display: flex; align-items: center; justify-content: center;
  font-size: 12px; font-weight: 600;
}
.ava-ai { background: var(--scoot-black); color: var(--scoot-yellow); }
.ava-me { background: var(--scoot-yellow); color: var(--scoot-black); }
.bubble {
  max-width: 72%; padding: 10px 14px; border-radius: 10px;
  background: #F7F6F1; border: 1px solid var(--scoot-surface-rail);
}
.round-me .bubble { background: #fffbe0; border-color: #f0e88a; }
.bubble-role { font-size: 11px; color: var(--scoot-ink-muted); margin-bottom: 4px; display: flex; gap: 8px; align-items: center; }
.follow-chip {
  font-size: 10px; font-weight: 600; padding: 0 6px;
  background: var(--scoot-black); color: var(--scoot-yellow); border-radius: 999px;
}
.bubble-text { font-size: 13.5px; line-height: 1.6; color: var(--scoot-black); white-space: pre-wrap; word-break: break-word; }
.bubble-time { margin-top: 4px; font-size: 11px; color: #a5a49d; font-variant-numeric: tabular-nums; }
.no-round { margin: 0; font-size: 12px; color: var(--scoot-ink-muted); }
.back-row { margin-top: 4px; }

@media (max-width: 640px) {
  .bubble { max-width: 85%; }
}
</style>
