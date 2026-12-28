<template>
  <div class="page wide-page">
    <!-- 页头在外层：右栏顶部与主列内容顶对齐（与求职者端同一套骨架） -->
    <div class="page-head">
      <div>
        <h2><span class="marker-title">管理后台</span></h2>
      </div>
    </div>

    <div class="layout-two">
      <div class="main-col">
        <el-tabs v-model="tab">
      <!-- ============ 岗位管理 ============ -->
      <el-tab-pane label="岗位管理" name="positions">
        <div class="bar">
          <el-button type="primary" size="small" @click="openPosDialog()">+ 新增岗位</el-button>
        </div>
        <el-table :data="positions">
          <el-table-column prop="id" label="ID" width="60" align="center" />
          <el-table-column prop="name" label="岗位名" />
          <el-table-column prop="description" label="说明" show-overflow-tooltip />
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? '启用' : '停用' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="160">
            <template #default="{ row }">
              <el-button size="small" @click="openPosDialog(row)">编辑</el-button>
              <el-button size="small" :type="row.enabled ? 'warning' : 'success'"
                @click="togglePos(row)">{{ row.enabled ? '停用' : '启用' }}</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- ============ 题库管理 ============ -->
      <el-tab-pane label="题库管理" name="questions">
        <div class="bar">
          <el-select v-model="qFilter.positionId" placeholder="全部岗位" clearable size="small" style="width:180px" @change="loadQuestions">
            <el-option v-for="p in positions" :key="p.id" :label="p.name" :value="p.id" />
          </el-select>
          <el-select v-model="qFilter.category" placeholder="全部题型" clearable size="small" style="width:130px" @change="loadQuestions">
            <el-option v-for="(label, key) in CAT" :key="key" :label="label" :value="key" />
          </el-select>
          <span class="spacer" />
          <el-button type="primary" size="small" @click="openQDialog()">+ 新增题目</el-button>
        </div>
        <el-table :data="questions">
          <el-table-column prop="positionId" label="岗位" width="160">
            <template #default="{ row }">{{ posName(row.positionId) }}</template>
          </el-table-column>
          <el-table-column prop="stem" label="题干" show-overflow-tooltip />
          <el-table-column label="题型" width="90">
            <template #default="{ row }">{{ CAT[row.category] }}</template>
          </el-table-column>
          <el-table-column prop="difficulty" label="难度" width="70" />
          <el-table-column label="操作" width="150">
            <template #default="{ row }">
              <el-button size="small" @click="openQDialog(row)">编辑</el-button>
              <el-popconfirm title="删除只影响未来新会话，已定稿答案与报告不受影响。确认删除？" @confirm="delQ(row)">
                <template #reference><el-button size="small" type="danger" plain>删除</el-button></template>
              </el-popconfirm>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- ============ 知识库管理 ============ -->
      <el-tab-pane label="知识库管理" name="kb">
        <div class="bar">
          <el-select v-model="kFilter.positionId" placeholder="全部岗位" clearable size="small" style="width:180px" @change="loadKnowledge">
            <el-option v-for="p in positions" :key="p.id" :label="p.name" :value="p.id" />
          </el-select>
          <span class="spacer" />
          <el-button type="primary" size="small" @click="openKDialog()">+ 新增条目</el-button>
        </div>
        <el-table :data="knowledge">
          <el-table-column prop="kbCode" label="编号" width="90" />
          <el-table-column label="分类" width="82">
            <template #default="{ row }">{{ CAT[row.category] || '技术知识' }}</template>
          </el-table-column>
          <el-table-column prop="topic" label="主题" width="180" show-overflow-tooltip />
          <el-table-column prop="content" label="正文" show-overflow-tooltip />
          <el-table-column prop="aliases" label="同义表达" width="160" show-overflow-tooltip />
          <el-table-column label="操作" width="150">
            <template #default="{ row }">
              <el-button size="small" @click="openKDialog(row)">编辑</el-button>
              <el-popconfirm title="删除后历史报告引用保留快照，未来评估不再引用。确认删除？" @confirm="delK(row)">
                <template #reference><el-button size="small" type="danger" plain>删除</el-button></template>
              </el-popconfirm>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- ============ JD 定向组卷 ============ -->
      <el-tab-pane label="JD 定向组卷" name="jd">
        <div class="bar">
          <el-select v-model="jdPositionId" placeholder="选择岗位" size="small" style="width:220px" @change="loadJd">
            <el-option v-for="p in positions" :key="p.id" :label="p.name" :value="p.id" />
          </el-select>
          <span class="spacer" />
          <el-button type="primary" size="small" :loading="saving" :disabled="!jdPositionId" @click="saveJd">保存 JD 并提取关键词</el-button>
          <el-button size="small" :disabled="!jdPositionId" @click="loadJdPreview">预览加权命中</el-button>
        </div>
        <el-form label-position="top">
          <el-form-item label="岗位 JD 原文（技术栈、职责与能力要求，至少 10 字）">
            <el-input v-model="jdText" type="textarea" :rows="5" maxlength="10000" show-word-limit placeholder="粘贴岗位招聘 JD，系统自动提取关键词并按权重参与组卷" />
          </el-form-item>
        </el-form>
        <div class="jd-block" v-if="jdKeywords.length">
          <b>提取关键词与权重</b>
          <div class="jd-tags">
            <el-tag v-for="k in jdKeywords" :key="k.keyword" size="small">{{ k.keyword }} · {{ k.weight }}</el-tag>
          </div>
        </div>
        <el-table v-if="jdPreview.length" :data="jdPreview" class="jd-preview">
          <el-table-column prop="questionId" label="ID" width="60" align="center" />
          <el-table-column prop="stem" label="命中题干" show-overflow-tooltip />
          <el-table-column prop="category" label="题型" width="90" />
          <el-table-column prop="score" label="匹配分" width="90" align="center" />
          <el-table-column label="命中关键词" width="240" show-overflow-tooltip>
            <template #default="{ row }">{{ (row.hits || []).join('、') }}</template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- ============ 岗位能力标注 + 定制卷盲评（第九组 P1） ============ -->
      <el-tab-pane label="能力盲评" name="competency">
        <CompetencyAdminPanel :positions="positions" />
      </el-tab-pane>
      </el-tabs>
      </div>

      <!-- 右栏信息位：与求职者端同一套全局样式 -->
      <aside class="rail">
        <div class="rail-quota">
          <div class="rail-label">AI 服务状态</div>
          <div class="rail-big" :class="{ 'ai-down': aiOk === false }">{{ aiOk == null ? '检测中' : aiOk ? '正常' : '不可用' }}</div>
          <div class="rail-bar">
            <div class="rail-bar-fill" :style="{ width: aiOk ? '100%' : '8%' }"></div>
          </div>
          <div class="rail-hint">{{ aiHint }}</div>
        </div>

        <div class="rail-card">
          <div class="rail-title">内容规模</div>
          <div class="mini-grid">
            <div class="mini"><div class="mini-label">岗位</div><div class="mini-num">{{ positions.length }}</div></div>
            <div class="mini"><div class="mini-label">已启用</div><div class="mini-num">{{ enabledCount }}</div></div>
            <div class="mini"><div class="mini-label">题目</div><div class="mini-num">{{ questions.length }}</div></div>
            <div class="mini"><div class="mini-label">知识条</div><div class="mini-num">{{ knowledge.length }}</div></div>
          </div>
          <div class="rail-hint">题目 / 知识条数字跟随上方筛选条件变化</div>
        </div>

        <div class="rail-card">
          <div class="rail-title">改动影响范围</div>
          <p class="rail-empty">停用岗位：不可发起新面试，进行中的会话可正常完成。删除题目 / 知识条：只影响未来新会话，已定稿的报告引用保留快照。</p>
        </div>
      </aside>
    </div>

    <!-- 岗位编辑对话框 -->
    <el-dialog v-model="posDialog" :title="posForm.id ? '编辑岗位' : '新增岗位'" width="460">
      <el-form label-position="top">
        <el-form-item label="岗位名"><el-input v-model="posForm.name" maxlength="50" /></el-form-item>
        <el-form-item label="说明（技术栈与面试侧重点）">
          <el-input v-model="posForm.description" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="posDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="savePos">保存</el-button>
      </template>
    </el-dialog>

    <!-- 题目编辑对话框 -->
    <el-dialog v-model="qDialog" :title="qForm.id ? '编辑题目' : '新增题目'" width="560">
      <el-form label-position="top">
        <el-form-item label="岗位">
          <el-select v-model="qForm.positionId" style="width:100%">
            <el-option v-for="p in positions" :key="p.id" :label="p.name" :value="p.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="题型">
          <el-select v-model="qForm.category" style="width:100%">
            <el-option v-for="(label, key) in CAT" :key="key" :label="label" :value="key" />
          </el-select>
        </el-form-item>
        <el-form-item label="难度">
          <el-radio-group v-model="qForm.difficulty">
            <el-radio value="EASY">简单</el-radio><el-radio value="MEDIUM">中等</el-radio><el-radio value="HARD">困难</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="题干">
          <el-input v-model="qForm.stem" type="textarea" :rows="3" maxlength="500" show-word-limit />
        </el-form-item>
        <el-form-item label="追问考点提示（每行一条，喂给 AI 的追问锚点）">
          <el-input v-model="qForm.hintsText" type="textarea" :rows="3" placeholder="如：缓存击穿与雪崩" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="qDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveQ">保存</el-button>
      </template>
    </el-dialog>

    <!-- 知识条目对话框 -->
    <el-dialog v-model="kDialog" :title="kForm.id ? '编辑知识条目' : '新增知识条目'" width="560">
      <el-form label-position="top">
        <el-form-item label="岗位">
          <el-select v-model="kForm.positionId" style="width:100%">
            <el-option v-for="p in positions" :key="p.id" :label="p.name" :value="p.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="主题"><el-input v-model="kForm.topic" maxlength="100" /></el-form-item>
        <el-form-item label="知识分类（检索时按分类硬过滤，避免跨类串库）">
          <el-select v-model="kForm.category" style="width:100%">
            <el-option v-for="(label, key) in CAT" :key="key" :label="label" :value="key" />
          </el-select>
        </el-form-item>
        <el-form-item label="正文（RAG 检索语料）">
          <el-input v-model="kForm.content" type="textarea" :rows="6" maxlength="5000" show-word-limit />
        </el-form-item>
        <el-form-item label="同义表达 / 别名（逗号分隔，用于提升 IDF 召回；不作为报告正文引用）">
          <el-input v-model="kForm.aliases" maxlength="500" placeholder="慢SQL,查询卡顿,执行计划,索引失效" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="kDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveK">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import {
  apiAdminPositions, apiAdminCreatePosition, apiAdminUpdatePosition,
  apiAdminQuestions, apiAdminCreateQuestion, apiAdminUpdateQuestion, apiAdminDeleteQuestion,
  apiAdminKnowledge, apiAdminCreateKnowledge, apiAdminUpdateKnowledge, apiAdminDeleteKnowledge,
  apiPositions, apiAdminJd, apiAdminUpsertJd, apiAdminJdPreview
} from '../api/http'
import { ApiError, ERROR_TEXT } from '../api/error'
import CompetencyAdminPanel from '../components/CompetencyAdminPanel.vue'

const tab = ref('positions')
const positions = ref([])
const questions = ref([])
const knowledge = ref([])
const saving = ref(false)
const jdPositionId = ref(null)
const jdText = ref('')
const jdKeywords = ref([])
const jdPreview = ref([])

/* AI 状态：管理端接口不带 aiAvailable，借公开岗位接口探测（LLM 健康检查是全局的） */
const aiOk = ref(null)
const aiHint = computed(() =>
  aiOk.value == null ? '正在检测大模型连通性…'
  : aiOk.value ? '可正常发起新面试与生成报告'
  : '暂无法发起新面试，请检查 DEEPSEEK_API_KEY 配置与网络')
const enabledCount = computed(() => positions.value.filter(p => p.enabled).length)

async function loadAiStatus() {
  try {
    const pub = await apiPositions()
    aiOk.value = pub.some(p => p.aiAvailable)
  } catch { aiOk.value = false }
}

const CAT = { TECH: '技术知识', PROJECT: '项目深挖', SCENARIO: '场景题', BEHAVIOR: '行为题' }
const qFilter = reactive({ positionId: null, category: null })
const kFilter = reactive({ positionId: null })

const posDialog = ref(false)
const posForm = reactive({ id: null, name: '', description: '' })
const qDialog = ref(false)
const qForm = reactive({ id: null, positionId: null, category: 'TECH', difficulty: 'MEDIUM', stem: '', hintsText: '' })
const kDialog = ref(false)
const kForm = reactive({ id: null, positionId: null, category: 'TECH', topic: '', content: '', aliases: '' })

onMounted(async () => {
  await loadPositions()
  await Promise.all([loadQuestions(), loadKnowledge()])
  if (jdPositionId.value) await loadJd()
  loadAiStatus()
})

async function loadPositions() {
  try {
    positions.value = await apiAdminPositions()
    if (!jdPositionId.value && positions.value.length) jdPositionId.value = positions.value[0].id
  } catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
}

async function loadJd() {
  jdPreview.value = []
  if (!jdPositionId.value) return
  try {
    const res = await apiAdminJd(jdPositionId.value)
    jdText.value = res.jdText || ''
    jdKeywords.value = res.keywords || []
  } catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
}

async function saveJd() {
  if (!jdPositionId.value || jdText.value.trim().length < 10) {
    ElMessage.warning('请粘贴至少 10 字的岗位 JD')
    return
  }
  saving.value = true
  try {
    const res = await apiAdminUpsertJd(jdPositionId.value, { jdText: jdText.value.trim() })
    jdKeywords.value = res.keywords || []
    ElMessage.success(`已保存 JD，提取 ${jdKeywords.value.length} 个关键词`)
    await loadJdPreview()
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(e.message)
  } finally { saving.value = false }
}

async function loadJdPreview() {
  try {
    const res = await apiAdminJdPreview(jdPositionId.value, 8)
    jdPreview.value = res.questions || []
    if (!jdPreview.value.length) ElMessage.info('暂无题干命中当前关键词')
  } catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
}
const posName = (id) => positions.value.find(p => p.id === id)?.name || id

async function loadQuestions() {
  try { questions.value = await apiAdminQuestions({ ...qFilter }) }
  catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
}
async function loadKnowledge() {
  try { knowledge.value = await apiAdminKnowledge({ ...kFilter }) }
  catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
}

// ---- 岗位 ----
function openPosDialog(row) {
  Object.assign(posForm, { id: row?.id || null, name: row?.name || '', description: row?.description || '' })
  posDialog.value = true
}
async function savePos() {
  saving.value = true
  try {
    if (posForm.id) await apiAdminUpdatePosition(posForm.id, { name: posForm.name, description: posForm.description })
    else await apiAdminCreatePosition({ name: posForm.name, description: posForm.description })
    posDialog.value = false
    await loadPositions()
    ElMessage.success('已保存')
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(ERROR_TEXT[e.code] || e.message)
  } finally { saving.value = false }
}
async function togglePos(row) {
  try {
    await apiAdminUpdatePosition(row.id, { enabled: !row.enabled })
    await loadPositions()
    ElMessage.success(row.enabled ? '已停用（进行中会话可完成，不可新发起）' : '已启用')
  } catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
}

// ---- 题库 ----
function openQDialog(row) {
  Object.assign(qForm, {
    id: row?.id || null,
    positionId: row?.positionId || positions.value[0]?.id,
    category: row?.category || 'TECH',
    difficulty: row?.difficulty || 'MEDIUM',
    stem: row?.stem || '',
    hintsText: (row?.followUpHints && safeParse(row.followUpHints).join('\n')) || ''
  })
  qDialog.value = true
}
function safeParse(json) {
  try { return JSON.parse(json) } catch { return [] }
}
async function saveQ() {
  const body = {
    positionId: qForm.positionId, category: qForm.category, difficulty: qForm.difficulty,
    stem: qForm.stem,
    followUpHints: qForm.hintsText.split('\n').map(s => s.trim()).filter(Boolean)
  }
  saving.value = true
  try {
    if (qForm.id) await apiAdminUpdateQuestion(qForm.id, body)
    else await apiAdminCreateQuestion(body)
    qDialog.value = false
    await loadQuestions()
    ElMessage.success('已保存（只影响未来新会话）')
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(ERROR_TEXT[e.code] || e.message)
  } finally { saving.value = false }
}
async function delQ(row) {
  try { await apiAdminDeleteQuestion(row.id); await loadQuestions(); ElMessage.success('已删除') }
  catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
}

// ---- 知识库 ----
function openKDialog(row) {
  Object.assign(kForm, {
    id: row?.id || null,
    positionId: row?.positionId || positions.value[0]?.id,
    category: row?.category || 'TECH', topic: row?.topic || '', content: row?.content || '', aliases: row?.aliases || ''
  })
  kDialog.value = true
}
async function saveK() {
  const body = {
    positionId: kForm.positionId, category: kForm.category, topic: kForm.topic,
    content: kForm.content, aliases: kForm.aliases
  }
  saving.value = true
  try {
    if (kForm.id) await apiAdminUpdateKnowledge(kForm.id, body)
    else await apiAdminCreateKnowledge(body)
    kDialog.value = false
    await loadKnowledge()
    ElMessage.success('已保存（历史报告引用保留快照）')
  } catch (e) {
    if (e instanceof ApiError) ElMessage.error(ERROR_TEXT[e.code] || e.message)
  } finally { saving.value = false }
}
async function delK(row) {
  try { await apiAdminDeleteKnowledge(row.id); await loadKnowledge(); ElMessage.success('已删除') }
  catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
}
</script>

<style scoped>
.bar { display: flex; gap: 10px; align-items: center; margin-bottom: 12px; }
.spacer { flex: 1; }
.ai-down { color: #ff8a80; }
.jd-block { margin: 4px 0 14px; font-size: 13px; }
.jd-tags { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; }
.jd-preview { margin-top: 8px; }
</style>
