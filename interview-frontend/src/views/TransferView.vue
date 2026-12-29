<template>
  <div class="page wide-page">
    <div class="page-head">
      <div>
        <h2><span class="marker-title">同能力迁移复答</span></h2>
        <p class="sub">先看首答缺了什么，再隔一周换业务背景重答；揭晓前只按 A/B 盲评，检验是记住原题还是会迁移</p>
      </div>
      <div class="head-actions">
        <el-select v-model="positionId" placeholder="选择岗位" style="width: 220px" @change="loadPosition">
          <el-option v-for="p in positions" :key="p.id" :label="p.name" :value="p.id" />
        </el-select>
        <el-button :loading="loading" @click="loadPosition">刷新</el-button>
      </div>
    </div>

    <div class="main-col">
      <!-- Pending 匿名盲评：来源只保存在服务端 -->
      <el-card v-if="pending" class="mb blind-card" shadow="never">
        <template #header>
          <div class="card-head">
            <div>
              <b>匿名复答对照 #{{ pending.id }} · {{ pending.competencyName }}</b>
              <div class="hint">A/B 哪份是首答、哪份是变式复答尚未揭晓。请按同一组评分要点分别判定，再给结论。</div>
            </div>
          </div>
        </template>
        <div class="rubric-box">
          <b>两种业务背景共用同一份评分要点</b>
          <ol class="rubric-list"><li v-for="p in pending.rubricPoints" :key="p">{{ p }}</li></ol>
        </div>
        <div class="answer-pair">
          <div class="answer-box"><div class="answer-label">匿名回答 A</div><div class="answer-text">{{ pending.answerA }}</div></div>
          <div class="answer-box"><div class="answer-label">匿名回答 B</div><div class="answer-text">{{ pending.answerB }}</div></div>
        </div>
        <el-table :data="reviewForm.judgments" size="small" class="mb">
          <el-table-column prop="point" label="能力要点" min-width="220" />
          <el-table-column label="A 命中" width="95" align="center">
            <template #default="{ row }"><el-switch v-model="row.hitA" /></template>
          </el-table-column>
          <el-table-column label="B 命中" width="95" align="center">
            <template #default="{ row }"><el-switch v-model="row.hitB" /></template>
          </el-table-column>
        </el-table>
        <el-form label-position="top">
          <el-form-item label="盲评结论（先判定要点，再选结论）">
            <el-radio-group v-model="reviewForm.verdict">
              <el-radio value="TRANSFER">迁移应用：换背景后仍能命中要点</el-radio>
              <el-radio value="MEMORIZED">停留在复述：换背景后未能应用</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="解题思路与判定说明（必填：说明两种背景如何对应同一能力，不能只写结论）">
            <el-input v-model="reviewForm.explanation" type="textarea" :rows="3" maxlength="1000" show-word-limit
              placeholder="例如：首答只会背 B+ 树定义；变式题要求解释间隙锁，复答能先定位锁范围，再说明幻读治理，说明已迁移到新场景。" />
          </el-form-item>
        </el-form>
        <div class="actions">
          <el-button @click="pending = null">稍后再评</el-button>
          <el-button type="primary" :loading="reviewing" @click="submitReview">提交盲评并揭晓首答/变式答</el-button>
        </div>
      </el-card>

      <!-- 题组库 -->
      <el-card class="mb" shadow="never">
        <template #header>
          <div class="card-head">
            <div><b>同能力变式题组</b><span class="hint"> 同一能力、不同业务背景；到期后优先从这些变式题开练</span></div>
            <el-button type="primary" plain :disabled="!groups.length" @click="openCreate()">新建匿名对照</el-button>
          </div>
        </template>
        <el-empty v-if="!loading && !groups.length" description="这个岗位还没有配置两个不同变式组的同能力题目，请联系管理员先完成岗位能力标注" :image-size="72" />
        <div v-for="g in groups" :key="g.competencyCode" class="group-block">
          <div class="group-head">
            <div><b>{{ g.competencyName }}</b></div>
            <span class="hint">{{ new Set(g.variants.map(q => q.variantGroup)).size }} 个变式组 · 共用 {{ g.rubricPoints.length }} 条评分要点</span>
            <el-button link type="primary" @click="openCreate(g.competencyCode)">用这组新建对照</el-button>
          </div>
          <div class="variant-grid">
            <div v-for="q in g.variants" :key="q.questionId" class="variant-item">
              <div class="variant-meta">{{ CAT[q.category] || q.category }}</div>
              <div class="variant-stem">{{ q.stem }}</div>
            </div>
          </div>
        </div>
      </el-card>

      <!-- 已揭晓对照 -->
      <div class="records-head"><b>我的复答对照记录</b><span class="hint"> 只有提交盲评后才揭晓来源并回填首答缺项；历史记录不展示未评来源</span></div>
      <el-empty v-if="!loading && !records.length" description="还没有复答对照记录" :image-size="68" />
      <el-card v-for="r in revealedRecords" :key="r.id" class="mb record-card" shadow="never">
        <div class="record-head">
          <div>
            <b>#{{ r.id }} · {{ r.competencyName }}</b>
            <span class="hint"> · {{ r.reviewedAt || r.updatedAt }} 揭晓</span>
          </div>
          <span class="verdict" :class="r.verdict === 'TRANSFER' ? 'is-transfer' : 'is-memorized'">{{ r.verdict === 'TRANSFER' ? '迁移应用' : '停留在复述' }}</span>
        </div>
        <div class="answer-pair">
          <div class="answer-box original">
            <div class="answer-label">首答 · 原始背景</div>
            <div class="q-ref">{{ r.firstStem }}</div>
            <div class="answer-text">{{ r.firstAnswer }}</div>
            <div class="point-block">
              <span class="point-label">首答缺失</span>
              <ul v-if="r.missingPoints?.length" class="point-list"><li v-for="p in r.missingPoints" :key="p">{{ p }}</li></ul>
              <span v-else class="point-empty">无缺项</span>
            </div>
          </div>
          <div class="answer-box variant">
            <div class="answer-label">变式复答 · 陌生背景</div>
            <div class="q-ref">{{ r.variantStem }}</div>
            <div class="answer-text">{{ r.variantAnswer }}</div>
            <div class="point-block">
              <span class="point-label">复答已命中</span>
              <ul v-if="r.keptPoints?.length" class="point-list"><li v-for="p in r.keptPoints" :key="p">{{ p }}</li></ul>
              <span v-else class="point-empty">暂未命中</span>
            </div>
          </div>
        </div>
        <el-table :data="r.pointJudgments || []" size="small" class="mb">
          <el-table-column prop="point" label="同一评分要点" min-width="240" />
          <el-table-column label="首答" width="95" align="center">
            <template #default="{ row }"><span class="hit-text" :class="row.hitOriginal ? 'is-hit' : 'is-miss'">{{ row.hitOriginal ? '命中' : '缺失' }}</span></template>
          </el-table-column>
          <el-table-column label="变式复答" width="110" align="center">
            <template #default="{ row }"><span class="hit-text" :class="row.hitVariant ? 'is-hit' : 'is-miss'">{{ row.hitVariant ? '命中' : '缺失' }}</span></template>
          </el-table-column>
        </el-table>
        <div class="explain"><b>解题思路解释：</b>{{ r.explanation }}</div>
      </el-card>
    </div>

    <!-- 新建匿名对照 -->
    <el-dialog v-model="createDialog" title="新建同能力匿名复答对照" width="760" top="6vh">
      <el-form label-position="top">
        <el-form-item label="能力项">
          <el-select v-model="createForm.competencyCode" style="width:100%" @change="applyGroup">
            <el-option v-for="g in groups" :key="g.competencyCode" :label="`${g.competencyName}（${g.competencyCode}）`" :value="g.competencyCode" />
          </el-select>
        </el-form-item>
        <div v-if="createForm.rubricPoints?.length" class="rubric-box">
          <b>本次两种背景使用同一组评分要点</b>
          <ol class="rubric-list"><li v-for="p in createForm.rubricPoints" :key="p">{{ p }}</li></ol>
        </div>
        <el-alert v-if="hasLinkedSession" type="success" :closable="false" class="linked-alert"
          :title="`已自动关联会话：首答 #${createForm.firstSessionId} → 变式复答 #${createForm.variantSessionId}。回答原文由服务端从本人会话导入，留空即可；无需手工复制。`" />
        <el-button v-if="hasLinkedSession" link size="small" class="unlink-btn" @click="unlinkSessions">取消自动关联，改为手动填写回答</el-button>
        <div class="form-pair">
          <el-form-item label="首答题目（原始业务背景）">
            <el-select v-model="createForm.firstQuestionId" style="width:100%">
              <el-option v-for="q in currentVariants" :key="q.questionId" :label="`${q.variantGroup || '未分组'} · Q${q.questionId}`" :value="q.questionId" />
            </el-select>
            <div class="q-preview">{{ currentVariants.find(q => q.questionId === createForm.firstQuestionId)?.stem }}</div>
            <el-input v-model="createForm.firstAnswer" type="textarea" :rows="4" maxlength="2000" show-word-limit
              :placeholder="createForm.firstSessionId ? '已关联首答会话，可留空自动导入；如填写须与会话原话一致' : '粘贴/填写首答原文；须与复答使用同一个能力要点'" />
          </el-form-item>
          <el-form-item label="变式复答题目（至少间隔一周后，换成不同业务背景）">
            <el-select v-model="createForm.variantQuestionId" style="width:100%">
              <el-option v-for="q in currentVariants" :key="q.questionId" :label="`${q.variantGroup || '未分组'} · Q${q.questionId}`" :value="q.questionId"
                :disabled="sameGroup(q)" />
            </el-select>
            <div class="q-preview">{{ currentVariants.find(q => q.questionId === createForm.variantQuestionId)?.stem }}</div>
            <el-input v-model="createForm.variantAnswer" type="textarea" :rows="4" maxlength="2000" show-word-limit
              :placeholder="createForm.variantSessionId ? '已关联本次变式会话，可留空自动导入；如填写须与会话原话一致' : '粘贴/填写陌生变式题的复答原文'" />
          </el-form-item>
        </div>
        <el-alert type="info" :closable="false" title="保存后只返回匿名 A/B 两份答案与共用要点；来源与题目编号在你提交盲评前不会返回。" />
      </el-form>
      <template #footer>
        <el-button @click="createDialog = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="createComparison">保存并开始匿名盲评</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  apiPositions, apiVariants, apiComparisons, apiCreateComparison, apiReviewComparison
} from '../api/http'
import { ApiError, ERROR_TEXT } from '../api/error'

const CAT = { TECH: '技术知识', PROJECT: '项目深挖', SCENARIO: '场景题', BEHAVIOR: '行为题' }
const route = useRoute()
const positions = ref([])
const positionId = ref(null)
const groups = ref([])
const records = ref([])
const loading = ref(false)
const pending = ref(null)
const reviewing = ref(false)
const createDialog = ref(false)
const creating = ref(false)
const reviewForm = reactive({ judgments: [], verdict: 'TRANSFER', explanation: '' })
const createForm = reactive({
  competencyCode: '', firstQuestionId: null, variantQuestionId: null,
  firstAnswer: '', variantAnswer: '', rubricPoints: [],
  firstSessionId: null, variantSessionId: null
})
const revealedRecords = computed(() => records.value.filter(r => r.status === 'REVEALED'))
const hasLinkedSession = computed(() => Boolean(createForm.firstSessionId && createForm.variantSessionId))
const currentGroup = computed(() => groups.value.find(g => g.competencyCode === createForm.competencyCode))
const currentVariants = computed(() => currentGroup.value?.variants || [])

onMounted(async () => {
  try {
    positions.value = await apiPositions()
    const wanted = Number(route.query.positionId)
    positionId.value = positions.value.find(p => p.id === wanted)?.id || positions.value[0]?.id
    if (positionId.value) {
      await loadPosition()
      if (route.query.firstSessionId && route.query.variantSessionId && route.query.competencyCode) openPrefillFromRoute()
    }
  } catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
})

async function loadPosition() {
  if (!positionId.value) return
  loading.value = true
  try {
    const [g, rs] = await Promise.all([apiVariants(positionId.value), apiComparisons()])
    groups.value = g.filter(x => x.variants?.some(v => v.competencyCode === x.competencyCode))
    records.value = rs
    if (!pending.value) {
      const firstPending = rs.find(r => r.status === 'PENDING')
      if (firstPending) openPending(firstPending)
    }
  } catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
  finally { loading.value = false }
}

function openPending(r) {
  pending.value = r
  reviewForm.verdict = 'TRANSFER'
  reviewForm.explanation = ''
  reviewForm.judgments = (r.rubricPoints || []).map(point => ({ point, hitA: false, hitB: false }))
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

async function submitReview() {
  if (!reviewForm.explanation.trim()) return ElMessage.warning('请填写解题思路与判定说明')
  reviewing.value = true
  try {
    const updated = await apiReviewComparison(pending.value.id, {
      pointJudgments: reviewForm.judgments.map(x => ({ point: x.point, hitA: !!x.hitA, hitB: !!x.hitB })),
      verdict: reviewForm.verdict, explanation: reviewForm.explanation.trim()
    })
    records.value = [updated, ...records.value.filter(r => r.id !== updated.id)]
    pending.value = null
    ElMessage.success(updated.verdict === 'TRANSFER' ? '已揭晓：判定为迁移应用' : '已揭晓：判定为停留在复述')
  } catch (e) { if (e instanceof ApiError) ElMessage.error(ERROR_TEXT[e.code] || e.message) }
  finally { reviewing.value = false }
}

function openCreate(code) {
  if (!groups.value.length) return
  createForm.competencyCode = code || groups.value[0].competencyCode
  applyGroup(createForm.competencyCode)
  createDialog.value = true
}

function applyGroup(code) {
  const g = groups.value.find(x => x.competencyCode === code)
  const vs = g?.variants || []
  const first = vs[0] || null
  const variant = vs.find(q => q.variantGroup !== first?.variantGroup) || null
  Object.assign(createForm, {
    competencyCode: code || '', rubricPoints: g?.rubricPoints || [],
    firstQuestionId: first?.questionId || null, variantQuestionId: variant?.questionId || null,
    firstAnswer: '', variantAnswer: '', firstSessionId: null, variantSessionId: null
  })
}

/** P2：从 InterviewView「生成迁移对照」进入，自动选好两段会话与同能力两题，回答由后端按会话导入。 */
function openPrefillFromRoute() {
  const code = String(route.query.competencyCode || '')
  const g = groups.value.find(x => x.competencyCode === code)
  if (!g) {
    ElMessage.warning('关联会话的能力项尚未配置可用的不同变式组，无法自动带入对照')
    return
  }
  applyGroup(code)
  const firstId = Number(route.query.firstQuestionId)
  const variantId = Number(route.query.variantQuestionId)
  const firstQ = g.variants.find(q => q.questionId === firstId)
  const variantQ = g.variants.find(q => q.questionId === variantId)
  if (!firstQ || !variantQ || firstQ.variantGroup === variantQ.variantGroup) {
    ElMessage.warning('关联会话中的两道题不属于该能力的两个不同变式组，请手动选择后复制回答')
    return
  }
  createForm.firstQuestionId = firstId
  createForm.variantQuestionId = variantId
  createForm.firstSessionId = Number(route.query.firstSessionId) || null
  createForm.variantSessionId = Number(route.query.variantSessionId) || null
  createDialog.value = true
}
function unlinkSessions() {
  createForm.firstSessionId = null
  createForm.variantSessionId = null
}

function sameGroup(q) {
  const first = currentVariants.value.find(x => x.questionId === createForm.firstQuestionId)
  return !!first && q.variantGroup === first.variantGroup
}

async function createComparison() {
  const first = currentVariants.value.find(q => q.questionId === createForm.firstQuestionId)
  const variant = currentVariants.value.find(q => q.questionId === createForm.variantQuestionId)
  if (!first || !variant || first.variantGroup === variant.variantGroup) {
    return ElMessage.warning('请选择同能力、不同变式组的两道题')
  }
  if ((!createForm.firstAnswer.trim() && !createForm.firstSessionId)
    || (!createForm.variantAnswer.trim() && !createForm.variantSessionId)) {
    return ElMessage.warning('请填写首答与变式复答原文')
  }
  creating.value = true
  try {
    const created = await apiCreateComparison({
      positionId: positionId.value, competencyCode: createForm.competencyCode,
      firstQuestionId: createForm.firstQuestionId, variantQuestionId: createForm.variantQuestionId,
      firstAnswer: createForm.firstAnswer.trim(), variantAnswer: createForm.variantAnswer.trim(),
      firstSessionId: createForm.firstSessionId, variantSessionId: createForm.variantSessionId
    })
    records.value = [created, ...records.value]
    createDialog.value = false
    openPending(created)
  } catch (e) { if (e instanceof ApiError) ElMessage.error(ERROR_TEXT[e.code] || e.message) }
  finally { creating.value = false }
}
</script>

<style scoped>
.mb { margin-bottom: 16px; }
.sub { margin: 6px 0 0; font-size: 13px; color: var(--scoot-ink-body); }
.head-actions { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; flex: none; }
/* 页头操作区在右侧与副标题底部对齐，正常流布局不遮挡文字 */
.page-head { align-items: flex-end; }
.card-head, .record-head, .group-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.hint { font-size: 12px; color: #6b675c; line-height: 1.6; }
.rubric-box { background: #faf8f1; border: 1px solid #ece6d4; border-radius: 8px; padding: 10px 12px; margin-bottom: 12px; font-size: 13px; }
.linked-alert { margin-bottom: 12px; }
.unlink-btn { margin: -4px 0 10px; }
.rubric-list { margin: 8px 0 0; padding-left: 20px; display: grid; gap: 4px; font-size: 13px; line-height: 1.6; color: #332f25; }
.rubric-list li::marker { color: #8a8474; font-variant-numeric: tabular-nums; }
.answer-pair, .form-pair { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; margin: 12px 0; }
.answer-box { border: 1px solid #e5dfcf; border-radius: 8px; padding: 12px 14px; background: #fffdf8; min-width: 0; }
.answer-box.original { border-top: 3px solid #8c8573; }
.answer-box.variant { border-top: 3px solid #d5b400; }
.answer-label { font-size: 12px; font-weight: 600; color: #5d5748; }
.q-ref { margin: 8px 0; font-size: 12px; color: #77715f; line-height: 1.6; }
.answer-text { white-space: pre-wrap; font-size: 13px; line-height: 1.75; color: #24221d; word-break: break-word; }
.point-block { margin-top: 12px; }
.point-label { display: block; font-size: 12px; font-weight: 600; color: #6b675c; margin-bottom: 4px; }
.point-list { margin: 0; padding-left: 16px; display: grid; gap: 2px; font-size: 12.5px; line-height: 1.6; color: #3d3a32; }
.point-list li::marker { color: #9a9484; }
.point-empty { font-size: 12.5px; color: #8a8577; }
.actions { display: flex; justify-content: flex-end; gap: 10px; }
.group-block { padding: 14px 0; border-top: 1px dashed #e7e1d1; }
.group-block:first-of-type { border-top: none; padding-top: 0; }
.group-head b { font-size: 14px; }
.variant-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; margin-top: 10px; }
.variant-item { background: #f8f6ef; border-radius: 8px; padding: 10px 12px; min-width: 0; }
.variant-meta { font-size: 12px; color: #6b675c; }
.variant-stem { margin-top: 6px; font-size: 13px; line-height: 1.65; color: #26241f; }
.records-head { display: flex; align-items: baseline; gap: 8px; margin: 22px 0 12px; flex-wrap: wrap; }
.records-head b { font-size: 15px; }
.record-head b { font-size: 14px; }
.verdict { display: inline-flex; align-items: center; gap: 6px; font-size: 13px; font-weight: 600; white-space: nowrap; }
.verdict::before { content: ''; width: 7px; height: 7px; border-radius: 50%; background: currentColor; }
.verdict.is-transfer { color: var(--scoot-ok-text); }
.verdict.is-memorized { color: var(--scoot-warn-text); }
.hit-text { font-size: 12px; font-weight: 600; }
.hit-text.is-hit { color: var(--scoot-ok-text); }
.hit-text.is-miss { color: #B04A3A; }
.explain { background: #fff8d8; border-left: 4px solid #e3c400; border-radius: 4px; padding: 10px 12px; font-size: 13px; line-height: 1.7; color: #332f25; }
.q-preview { margin-top: 8px; padding: 8px 10px; border-left: 3px solid #d9d2bc; background: #faf8f1; font-size: 12px; color: #605b4c; line-height: 1.6; min-height: 18px; }
@media (max-width: 900px) {
  .answer-pair, .form-pair, .variant-grid { grid-template-columns: 1fr; }
  .page-head { align-items: flex-start; flex-wrap: wrap; }
}
</style>
