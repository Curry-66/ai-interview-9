<template>
  <div class="page wide-page">
    <div class="page-head">
      <div>
        <h2><span class="marker-title">收藏夹与自建套卷</span></h2>
        <p class="sub">收藏值得反复练的题，按自己的节奏组一套卷子开练</p>
      </div>
      <el-button type="primary" @click="openCreate">新建套卷</el-button>
    </div>

    <div class="main-col">
      <el-card class="mb stat-card">
        <div class="stat-grid">
          <div class="stat"><b>{{ favorites.length }}</b><span>收藏题目</span></div>
          <div class="stat"><b>{{ papers.length }}</b><span>自建套卷</span></div>
          <div class="stat"><b>{{ totalPaperItems }}</b><span>套卷题目总数</span></div>
        </div>
      </el-card>

      <el-card class="mb">
        <h3>自建套卷</h3>
        <div v-for="p in papers" :key="p.id" class="item-row">
          <div class="item-main">
            <div class="item-title"><b>{{ p.title }}</b><span class="tag">{{ p.positionName }}</span><span class="tag">{{ p.questionCount }} 题</span></div>
            <div class="item-desc" v-if="p.description">{{ p.description }}</div>
          </div>
          <div class="item-actions">
            <el-button size="small" type="primary" :loading="starting === p.id" @click="start(p)">用这套卷面试</el-button>
            <el-button size="small" link type="danger" @click="removePaper(p)">删除</el-button>
          </div>
        </div>
        <el-empty v-if="!papers.length" description="还没有套卷——点页头中间「新建套卷」自己组一套" :image-size="70" />
      </el-card>

      <el-card>
        <h3>收藏的题目</h3>
        <div v-for="f in favorites" :key="f.id" class="item-row">
          <div class="item-main">
            <div class="item-title"><b>{{ f.stem }}</b></div>
            <div class="item-desc">
              {{ f.positionName }} · {{ CAT_TEXT[f.category] || f.category }}
              <template v-if="f.note"> · {{ f.note }}</template>
            </div>
          </div>
          <div class="item-actions">
            <el-button size="small" link type="danger" @click="unfavorite(f)">取消收藏</el-button>
          </div>
        </div>
        <el-empty v-if="!favorites.length" description="还没有收藏题目" :image-size="70" />
      </el-card>
    </div>

    <el-dialog v-model="createOpen" title="新建自建套卷" width="620px" append-to-body>
      <el-form label-width="80px">
        <el-form-item label="套卷名称">
          <el-input v-model="form.title" maxlength="80" placeholder="例如：Java 高频基础冲刺卷" />
        </el-form-item>
        <el-form-item label="所属岗位">
          <el-select v-model="form.positionId" placeholder="选择岗位" style="width: 100%" @change="onPositionChange">
            <el-option v-for="p in positions" :key="p.id" :label="p.name" :value="p.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="选题">
          <div class="pick-bar">
            <el-button size="small" link type="primary" :disabled="!form.positionId" @click="pickFavorites">从我的收藏一键填入</el-button>
            <span>已选 {{ form.questionIds.length }} / 20 题</span>
          </div>
          <el-select v-model="form.questionIds" multiple filterable collapse-tags collapse-tags-tooltip
                     placeholder="按题干搜索并选择题目" style="width: 100%" :disabled="!form.positionId">
            <el-option v-for="q in bank" :key="q.id" :label="`${q.stem.slice(0, 60)}（${CAT_TEXT[q.category] || q.category}）`" :value="q.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="form.description" maxlength="300" type="textarea" :rows="2" placeholder="选填" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createOpen = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="submitCreate">创建套卷</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  apiFavorites, apiRemoveFavorite, apiPapers, apiCreatePaper, apiDeletePaper,
  apiStartPaperSession, apiPositions, apiPositionQuestions
} from '../api/http'
import { ApiError } from '../api/error'

const router = useRouter()
const favorites = ref([])
const papers = ref([])
const positions = ref([])
const bank = ref([])
const createOpen = ref(false)
const creating = ref(false)
const starting = ref('')
const form = ref({ title: '', positionId: null, description: '', questionIds: [] })

const CAT_TEXT = { TECH: '技术', PROJECT: '项目', SCENARIO: '场景', BEHAVIOR: '行为' }
const totalPaperItems = computed(() => papers.value.reduce((a, p) => a + (p.questionCount || 0), 0))

async function load() {
  try {
    const [f, p, ps] = await Promise.all([apiFavorites(), apiPapers(), apiPositions()])
    favorites.value = f || []
    papers.value = p || []
    positions.value = ps || []
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  }
}

function openCreate() {
  form.value = { title: '', positionId: positions.value[0]?.id || null, description: '', questionIds: [] }
  bank.value = []
  createOpen.value = true
  if (form.value.positionId) onPositionChange(form.value.positionId)
}

async function onPositionChange(pid) {
  form.value.questionIds = []
  try { bank.value = await apiPositionQuestions(pid) } catch { bank.value = [] }
}

function pickFavorites() {
  const ids = favorites.value
    .filter(f => f.positionId === form.value.positionId)
    .map(f => f.questionId).slice(0, 20)
  form.value.questionIds = ids
  if (!ids.length) ElMessage.info('该岗位暂无收藏题目，请从题库手动选择')
}

async function submitCreate() {
  if (!form.value.title?.trim() || !form.value.positionId || !form.value.questionIds.length) {
    ElMessage.warning('请填写名称、岗位并至少选择 1 道题')
    return
  }
  creating.value = true
  try {
    await apiCreatePaper({
      title: form.value.title.trim(),
      positionId: form.value.positionId,
      description: form.value.description || null,
      questionIds: form.value.questionIds
    })
    createOpen.value = false
    ElMessage.success('套卷已创建')
    await load()
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  } finally { creating.value = false }
}

async function start(p) {
  starting.value = p.id
  try {
    const s = await apiStartPaperSession(p.id)
    router.push(`/interview/${s.id}`)
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  } finally { starting.value = '' }
}

async function removePaper(p) {
  try {
    await apiDeletePaper(p.id)
    ElMessage.success('套卷已删除')
    await load()
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  }
}

async function unfavorite(f) {
  try {
    await apiRemoveFavorite(f.questionId)
    ElMessage.success('已取消收藏')
    await load()
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  }
}

onMounted(load)
</script>

<style scoped>
.mb { margin-bottom: 16px; }
.mb h3, h3 { margin: 0 0 12px; font-size: 15px; font-weight: 600; }
.sub { margin: 6px 0 0; font-size: 13px; color: var(--scoot-ink-body); }
.stat-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 12px; }
.stat { text-align: center; padding: 8px 4px; }
.stat + .stat { border-left: 1px solid #E9E6DA; }
.stat b { display: block; font-size: 24px; font-weight: 700; font-variant-numeric: tabular-nums; color: var(--scoot-black); }
.stat span { font-size: 12px; color: var(--scoot-ink-body); }
.item-row { display: flex; align-items: center; justify-content: space-between; gap: 16px; padding: 11px 0; }
.item-row + .item-row { border-top: 1px solid #F0EEE5; }
.item-main { min-width: 0; flex: 1; }
.item-title { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; font-size: 13px; }
.item-title b { font-weight: 600; color: var(--scoot-black); }
.tag { font-size: 11px; color: var(--scoot-ink-body); background: #F2F0E7; padding: 2px 7px; border-radius: 4px; }
.item-desc { margin-top: 5px; font-size: 12px; color: var(--scoot-ink-body); }
.item-actions { display: flex; align-items: center; gap: 8px; flex: none; }
.pick-bar { display: flex; align-items: center; justify-content: space-between; width: 100%; font-size: 12px; color: var(--scoot-ink-body); margin-bottom: 6px; }
/* 页头「新建套卷」居中：脱离左侧标题流，绝对定位在页头水平中点（窄屏回退为跟随流式布局） */
.page-head > .el-button { position: absolute; left: 50%; top: 50%; transform: translate(-50%, -50%); margin: 0; }
@media (max-width: 640px) {
  .item-row { flex-direction: column; align-items: flex-start; }
  .page-head > .el-button { position: static; transform: none; }
}
</style>
