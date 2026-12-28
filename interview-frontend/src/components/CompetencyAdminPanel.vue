<template>
  <div class="comp-panel">
    <div class="bar">
      <el-select v-model="positionId" placeholder="选择岗位" style="width: 230px" @change="loadAll">
        <el-option v-for="p in positions" :key="p.id" :label="p.name" :value="p.id" />
      </el-select>
      <el-tag v-if="detail?.jdConfigured" type="success" effect="plain">已接 V12 JD 关键词</el-tag>
      <el-tag v-else type="info" effect="plain">未录入 JD：定制卷回退能力标注题</el-tag>
      <span class="spacer" />
      <el-button size="small" :loading="loading" @click="loadAll">刷新</el-button>
    </div>

    <el-empty v-if="!positionId" description="先选择一个岗位" :image-size="76" />
    <el-tabs v-else v-model="section">
      <el-tab-pane label="① 能力项与题目标注" name="config">
        <el-alert type="info" :closable="false" class="mb"
          title="盲评前先由教师列出岗位能力项（任务清单）。每项能力配同一套评分要点，供一周后变式复答沿用。" />
        <div class="section-head">
          <b>岗位能力项</b>
          <span class="hint">编码用于题目标注与报告追溯，例如 DB-INDEX / SPRING-JVM</span>
          <span class="spacer" />
          <el-button size="small" @click="addCompetency">+ 添加能力项</el-button>
        </div>
        <el-table :data="form.competencies" size="small" class="mb">
          <el-table-column label="编码" width="150">
            <template #default="{ row }"><el-input v-model="row.code" size="small" maxlength="40" placeholder="DB-INDEX" /></template>
          </el-table-column>
          <el-table-column label="能力项" width="170">
            <template #default="{ row }"><el-input v-model="row.name" size="small" maxlength="80" placeholder="数据库与索引设计" /></template>
          </el-table-column>
          <el-table-column label="共用评分要点（每行一条）">
            <template #default="{ row }">
              <el-input v-model="row.rubricText" type="textarea" :rows="2" maxlength="500" placeholder="索引结构与适用场景&#10;事务隔离与并发异常" />
            </template>
          </el-table-column>
          <el-table-column label="操作" width="68" align="center">
            <template #default="{ $index }"><el-button link type="danger" @click="form.competencies.splice($index, 1)">移除</el-button></template>
          </el-table-column>
        </el-table>

        <div class="section-head">
          <b>题目能力与变式组</b>
          <span class="hint">同一能力下，变式组不同 = 业务背景不同；至少两组才可做陌生变式复答</span>
        </div>
        <el-table :data="form.questions" size="small" max-height="360" class="mb">
          <el-table-column prop="questionId" label="ID" width="56" align="center" />
          <el-table-column prop="stem" label="题干" min-width="260" show-overflow-tooltip />
          <el-table-column label="岗位能力项" width="215">
            <template #default="{ row }">
              <el-select v-model="row.competencyCode" clearable size="small" placeholder="未标注" @change="(v) => { if (!v) row.variantGroup = '' }">
                <el-option v-for="c in form.competencies.filter(x => x.code)" :key="c.code" :label="`${c.name || c.code}（${c.code}）`" :value="c.code.trim().toUpperCase()" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="变式组" width="155">
            <template #default="{ row }"><el-input v-model="row.variantGroup" size="small" maxlength="40" :disabled="!row.competencyCode" placeholder="如 BPLUS-TREE" /></template>
          </el-table-column>
        </el-table>
        <el-button type="primary" :loading="saving" @click="save">保存能力项与题目标注</el-button>
        <span class="hint save-hint">保存只影响后续新组卷与盲评，已有问答快照不变</span>
      </el-tab-pane>

      <el-tab-pane label="② 匿名 A/B 盲评" name="blind">
        <el-alert type="info" :closable="false" class="mb"
          title="系统用同一岗位、同题量生成普通卷与定制卷，揭晓前只返回 A/B。请逐题标出“这道题能验证哪些能力项”，再揭晓比较遗漏任务数与重题数。" />
        <div v-if="!blind && !result" class="start-box">
          <p>当前能力项：<b>{{ form.competencies.length }}</b> 项，同题量均为 <b>{{ blindSizeHint }}</b> 道；两种来源的标签不会出现在匿名卷中。</p>
          <el-button type="primary" :loading="creating" @click="createBlind">生成匿名 A/B 对照卷</el-button>
        </div>

        <template v-if="blind && !result">
          <div class="blind-head">
            <div>
              <b>匿名卷对照</b>
              <span class="hint">记录 #{{ blind.reviewId }} · 配对指纹 {{ blind.pairFingerprint }}</span>
            </div>
            <span class="spacer" />
            <span class="hint">逐题选择已覆盖的能力项，未选表示这道题不能验证任何任务</span>
          </div>
          <div class="task-legend">
            <el-tag v-for="t in blind.tasks" :key="t.code" size="small" effect="plain">{{ t.name }} · {{ t.code }}</el-tag>
          </div>
          <div class="papers">
            <el-card v-for="paper in [blind.paperA, blind.paperB]" :key="paper.label" shadow="never" class="paper-card">
              <template #header><div class="paper-title"><b>匿名卷 {{ paper.label }}</b><span>{{ paper.questions.length }} 道题 · 来源未揭晓</span></div></template>
              <div v-for="(q, qi) in paper.questions" :key="q.questionId" class="blind-q">
                <div class="q-text"><span class="q-no">{{ qi + 1 }}</span>{{ q.stem }}</div>
                <el-select v-model="judgments[`${paper.label}:${q.questionId}`]" multiple collapse-tags collapse-tags-tooltip
                  clearable size="small" placeholder="选择这道题能验证的能力项" style="width: 100%">
                  <el-option v-for="t in blind.tasks" :key="t.code" :label="`${t.name}（${t.code}）`" :value="t.code" />
                </el-select>
              </div>
            </el-card>
          </div>
          <div class="submit-row">
            <el-button @click="blind = null">放弃本次</el-button>
            <el-button type="primary" :loading="submittingBlind" @click="submitBlind">提交逐题判断并揭晓来源</el-button>
          </div>
        </template>

        <template v-if="result">
          <el-card shadow="never" class="result-card">
            <div class="result-head">
              <div>
                <b>揭晓结果 · 记录 #{{ result.reviewId }}</b>
                <span class="hint">配对指纹 {{ result.pairFingerprint }} · 每条覆盖都指向具体一道题</span>
              </div>
              <span class="spacer" />
              <el-tag :type="result.paperASource === 'CUSTOM' ? 'warning' : 'info'">A = {{ sourceText(result.paperASource) }}</el-tag>
              <el-tag :type="result.paperBSource === 'CUSTOM' ? 'warning' : 'info'">B = {{ sourceText(result.paperBSource) }}</el-tag>
            </div>
            <div class="result-stats">
              <div><b>{{ result.customCovered }}/{{ result.totalTasks }}</b><span>定制卷覆盖任务</span></div>
              <div><b>{{ result.normalCovered }}/{{ result.totalTasks }}</b><span>普通卷覆盖任务</span></div>
              <div><b>{{ signed(result.coverageDelta) }}</b><span>覆盖差（定制 − 普通）</span></div>
              <div><b>{{ result.normalMissedTaskCount }} → {{ result.customMissedTaskCount }}</b><span>遗漏任务数（普通 → 定制）</span></div>
              <div><b>{{ result.duplicateCount }}</b><span>两卷重题数</span></div>
            </div>
            <el-table :data="result.coverage" size="small" class="mb">
              <el-table-column label="岗位能力项（任务）" width="200">
                <template #default="{ row }"><b>{{ row.name }}</b><div class="code">{{ row.code }}</div></template>
              </el-table-column>
              <el-table-column label="普通卷">
                <template #default="{ row }">
                  <el-tag :type="row.normalCovered ? 'success' : 'danger'" size="small">{{ row.normalCovered ? '已覆盖' : '遗漏' }}</el-tag>
                  <div v-for="e in row.normalEvidence" :key="e.questionId" class="ev"><span>卷 {{ e.paper }} · Q{{ e.questionId }}</span>{{ e.stem }}</div>
                </template>
              </el-table-column>
              <el-table-column label="定制卷">
                <template #default="{ row }">
                  <el-tag :type="row.customCovered ? 'success' : 'danger'" size="small">{{ row.customCovered ? '已覆盖' : '遗漏' }}</el-tag>
                  <div v-for="e in row.customEvidence" :key="e.questionId" class="ev"><span>卷 {{ e.paper }} · Q{{ e.questionId }}</span>{{ e.stem }}</div>
                </template>
              </el-table-column>
            </el-table>
            <div class="evidence-strip">
              <div>
                <b>逐题覆盖判断</b>
                <div v-for="q in result.questionCoverage" :key="`${q.paper}:${q.questionId}`" class="judge-line">
                  <el-tag size="small" effect="plain">卷 {{ q.paper }} · {{ sourceText(q.source) }} · Q{{ q.questionId }}</el-tag>
                  <span>{{ q.coveredCodes.length ? q.coveredCodes.join('、') : '不能验证任何任务' }}</span>
                </div>
              </div>
              <div v-if="result.jdEvidence?.length">
                <b>V12 JD 关键词命中（仅定制卷）</b>
                <div v-for="j in result.jdEvidence" :key="j.questionId" class="judge-line">
                  <el-tag size="small" type="warning" effect="plain">Q{{ j.questionId }}</el-tag>
                  <span>{{ j.hits.join('、') }}</span>
                </div>
              </div>
            </div>
            <div class="submit-row">
              <el-button @click="resetBlind">再评一轮</el-button>
            </div>
          </el-card>
        </template>

        <div class="history">
          <div class="section-head">
            <b>盲评记录</b>
            <span class="hint">每条记录绑定一名评审人；第二名管理员新建记录会得到相同配对指纹，可独立复核差异</span>
          </div>
          <div v-if="reviewPairs.length" class="dual-review">
            <div class="dual-title">
              <b>双评复核</b>
              <span class="hint">按配对指纹聚合；只有已揭晓的独立评审才进入一致性比对</span>
            </div>
            <el-card v-for="pair in reviewPairs" :key="pair.fingerprint" shadow="never" class="pair-card">
              <template #header>
                <div class="pair-head">
                  <div>
                    <b>配对 {{ pair.fingerprint }}</b>
                    <span class="hint"> 已揭晓 {{ pair.reviewers.length }} 位评审人 · 共 {{ pair.records.length }} 条记录</span>
                  </div>
                  <el-tag v-if="pair.reviewers.length >= 2" :type="pair.disagreementCount ? 'warning' : 'success'">
                    {{ pair.disagreementCount ? `${pair.disagreementCount} 项有分歧` : '双评全部一致' }}
                  </el-tag>
                  <el-tag v-else type="info">待第二位评审人独立复核</el-tag>
                </div>
              </template>
              <el-table :data="pair.taskRows" size="small">
                <el-table-column label="能力项（任务）" min-width="150">
                  <template #default="{ row }"><b>{{ row.name }}</b><div class="code">{{ row.code }}</div></template>
                </el-table-column>
                <el-table-column v-for="rv in pair.reviewers" :key="rv.reviewerId" :label="`评审 #${rv.reviewerId}（定制 / 普通）`" min-width="170">
                  <template #default="{ row }">
                    <el-tag size="small" :type="rv.byCode[row.code]?.custom ? 'success' : 'danger'" effect="plain">定制{{ rv.byCode[row.code]?.custom ? '覆盖' : '遗漏' }}</el-tag>
                    <span class="normal-mark">普通{{ rv.byCode[row.code]?.normal ? '覆盖' : '遗漏' }}</span>
                  </template>
                </el-table-column>
                <el-table-column v-if="pair.reviewers.length >= 2" label="复核结论" width="104" align="center">
                  <template #default="{ row }">
                    <el-tag size="small" :type="row.agreed ? 'success' : 'warning'">{{ row.agreed ? '一致' : '有分歧' }}</el-tag>
                  </template>
                </el-table-column>
              </el-table>
              <div v-if="pair.reviewers.length < 2" class="hint pair-note">当前只有评审 #{{ pair.reviewers[0]?.reviewerId }} 的已揭晓结论；请由第二位管理员使用自己的账号新建同岗位盲评，提交后这里自动并列显示分歧。</div>
            </el-card>
          </div>
          <el-table :data="records" size="small">
            <el-table-column prop="id" label="#" width="56" align="center" />
            <el-table-column prop="reviewerId" label="评审人" width="80" align="center" />
            <el-table-column label="配对指纹" width="140"><template #default="{ row }"><span class="code">{{ row.pairFingerprint }}</span></template></el-table-column>
            <el-table-column label="状态" width="92"><template #default="{ row }"><el-tag size="small" :type="row.revealed ? 'success' : 'info'">{{ row.revealed ? '已揭晓' : '未揭晓' }}</el-tag></template></el-table-column>
            <el-table-column label="覆盖对比" min-width="200">
              <template #default="{ row }">
                <span v-if="row.revealed">普通 {{ row.summary?.normalCovered }} / 定制 {{ row.summary?.customCovered }}，差 {{ signed(row.summary?.coverageDelta ?? 0) }}，重题 {{ row.summary?.duplicateCount }}</span>
                <span v-else class="hint">来源与统计在提交前不返回</span>
              </template>
            </el-table-column>
            <el-table-column prop="createdAt" label="创建时间" width="155" />
          </el-table>
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  apiAdminCompetencies, apiAdminSaveCompetencies, apiAdminCreateBlindPaper,
  apiAdminSubmitBlindReview, apiAdminBlindRecords
} from '../api/http'
import { ApiError, ERROR_TEXT } from '../api/error'

const props = defineProps({ positions: { type: Array, default: () => [] } })
const positionId = ref(null)
const detail = ref(null)
const loading = ref(false)
const saving = ref(false)
const creating = ref(false)
const submittingBlind = ref(false)
const section = ref('config')
const blind = ref(null)
const result = ref(null)
const records = ref([])
const judgments = reactive({})
const form = reactive({ competencies: [], questions: [] })
const blindSizeHint = computed(() => Math.min(5, Math.floor(form.questions.length / 2)))
/** 只聚合已有揭晓结论的独立评审；未揭晓记录不泄露来源，也不参与一致性判断。 */
const reviewPairs = computed(() => {
  const groups = new Map()
  for (const r of records.value) {
    if (!r.revealed || !r.summary || !r.pairFingerprint) continue
    if (!groups.has(r.pairFingerprint)) groups.set(r.pairFingerprint, { fingerprint: r.pairFingerprint, records: [] })
    groups.get(r.pairFingerprint).records.push(r)
  }
  return [...groups.values()].map(g => {
    const byReviewer = new Map()
    for (const r of g.records) {
      const prev = byReviewer.get(r.reviewerId)
      if (!prev || r.id > prev.id) byReviewer.set(r.reviewerId, r)
    }
    const reviewers = [...byReviewer.entries()].map(([reviewerId, record]) => ({
      reviewerId,
      record,
      byCode: Object.fromEntries((record.summary?.coverage || []).map(c => [c.code, { custom: !!c.customCovered, normal: !!c.normalCovered }]))
    }))
    const base = reviewers[0]?.record?.summary?.coverage || []
    const taskRows = base.map(c => {
      const marks = reviewers.map(rv => !!rv.byCode[c.code]?.custom)
      return {
        code: c.code, name: c.name,
        agreed: marks.every(m => m === marks[0])
      }
    })
    return {
      fingerprint: g.fingerprint, records: g.records, reviewers, taskRows,
      disagreementCount: reviewers.length >= 2 ? taskRows.filter(t => !t.agreed).length : 0
    }
  }).sort((a, b) => Math.max(...b.records.map(r => r.id)) - Math.max(...a.records.map(r => r.id)))
    .slice(0, 3)
})

watch(() => props.positions, (list) => {
  if (!positionId.value && list?.length) { positionId.value = list[0].id; loadAll() }
}, { immediate: true })

onMounted(() => { if (positionId.value && !detail.value) loadAll() })

function applyDetail(res) {
  detail.value = res
  form.competencies = (res.competencies || []).map(c => ({
    code: c.code, name: c.name, description: c.description || '',
    rubricText: (c.rubricPoints || []).join('\n'), sortOrder: c.sortOrder
  }))
  form.questions = (res.questions || []).map(q => ({
    questionId: q.questionId, stem: q.stem, category: q.category,
    competencyCode: q.competencyCode || '', variantGroup: q.variantGroup || ''
  }))
}

async function loadAll() {
  if (!positionId.value) return
  loading.value = true
  try {
    applyDetail(await apiAdminCompetencies(positionId.value))
    records.value = await apiAdminBlindRecords(positionId.value)
    resetBlind()
  } catch (e) { if (e instanceof ApiError) ElMessage.error(e.message) }
  finally { loading.value = false }
}

function addCompetency() {
  form.competencies.push({ code: '', name: '', description: '', rubricText: '', sortOrder: form.competencies.length + 1 })
}

async function save() {
  saving.value = true
  try {
    const payload = {
      competencies: form.competencies.map((c, i) => ({
        code: c.code.trim().toUpperCase(), name: c.name.trim(), description: c.description,
        rubricPoints: c.rubricText.split('\n').map(s => s.trim()).filter(Boolean), sortOrder: i + 1
      })),
      questions: form.questions.filter(q => q.competencyCode).map(q => ({
        questionId: q.questionId, competencyCode: q.competencyCode,
        variantGroup: q.variantGroup?.trim().toUpperCase() || ''
      }))
    }
    applyDetail(await apiAdminSaveCompetencies(positionId.value, payload))
    ElMessage.success('能力项、评分要点与题目标注已保存')
  } catch (e) { if (e instanceof ApiError) ElMessage.error(ERROR_TEXT[e.code] || e.message) }
  finally { saving.value = false }
}

function resetBlind() {
  blind.value = null
  result.value = null
  Object.keys(judgments).forEach(k => delete judgments[k])
}

async function createBlind() {
  if (!form.competencies.length) return ElMessage.warning('请先配置并保存岗位能力项')
  creating.value = true
  try {
    result.value = null
    blind.value = await apiAdminCreateBlindPaper(positionId.value)
    Object.keys(judgments).forEach(k => delete judgments[k])
    for (const paper of [blind.value.paperA, blind.value.paperB]) {
      for (const q of paper.questions) judgments[`${paper.label}:${q.questionId}`] = []
    }
  } catch (e) { if (e instanceof ApiError) ElMessage.error(ERROR_TEXT[e.code] || e.message) }
  finally { creating.value = false }
}

async function submitBlind() {
  const judgmentsPayload = []
  for (const paper of [blind.value.paperA, blind.value.paperB]) {
    for (const q of paper.questions) {
      judgmentsPayload.push({ paper: paper.label, questionId: q.questionId, coveredCodes: judgments[`${paper.label}:${q.questionId}`] || [] })
    }
  }
  submittingBlind.value = true
  try {
    result.value = await apiAdminSubmitBlindReview(positionId.value, blind.value.reviewId, { judgments: judgmentsPayload })
    blind.value = null
    records.value = await apiAdminBlindRecords(positionId.value)
    ElMessage.success('已揭晓来源并固化逐题覆盖证据')
  } catch (e) { if (e instanceof ApiError) ElMessage.error(ERROR_TEXT[e.code] || e.message) }
  finally { submittingBlind.value = false }
}

const sourceText = (s) => s === 'CUSTOM' ? '定制卷' : s === 'NORMAL' ? '普通卷（对照）' : s || ''
const signed = (n) => n > 0 ? `+${n}` : String(n)
</script>

<style scoped>
.comp-panel { min-width: 0; }
.bar, .section-head, .blind-head, .result-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.bar { margin-bottom: 8px; }
.section-head { margin: 16px 0 10px; }
.section-head b { font-size: 14px; }
.spacer { flex: 1; }
.mb { margin-bottom: 14px; }
.hint { font-size: 12px; color: #6b675c; line-height: 1.6; }
.save-hint { margin-left: 12px; }
.start-box { padding: 18px 0 10px; font-size: 13px; color: #3d3a32; line-height: 1.8; }
.blind-head { margin: 4px 0 10px; }
.task-legend { display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 12px; }
.papers { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.paper-card { min-width: 0; }
.paper-title { display: flex; align-items: baseline; gap: 10px; }
.paper-title span { font-size: 12px; color: #6b675c; }
.blind-q { padding: 10px 0; border-bottom: 1px dashed #e6e1d3; }
.blind-q:last-child { border-bottom: none; padding-bottom: 0; }
.q-text { display: flex; gap: 8px; font-size: 13px; line-height: 1.6; margin-bottom: 8px; color: #24221d; }
.q-no { flex: none; width: 21px; height: 21px; border-radius: 50%; background: #1f1e1a; color: #ffe900; display: inline-flex; align-items: center; justify-content: center; font-size: 11px; font-weight: 700; }
.submit-row { display: flex; justify-content: flex-end; gap: 10px; margin-top: 14px; }
.result-card { border: 1px solid #e3decb; }
.result-stats { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 10px; margin: 14px 0; }
.result-stats > div { background: #f7f5ee; border: 1px solid #e9e4d5; border-radius: 8px; padding: 10px 12px; }
.result-stats b { display: block; font-size: 20px; color: #1f1e1a; font-variant-numeric: tabular-nums; }
.result-stats span { font-size: 12px; color: #6b675c; }
.code { font-family: Consolas, 'Courier New', monospace; font-size: 11px; color: #77715f; }
.ev { margin-top: 6px; font-size: 12px; line-height: 1.55; color: #424035; }
.ev span { display: inline-block; margin-right: 6px; font-weight: 600; color: #1f1e1a; }
.evidence-strip { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; padding: 12px 14px; background: #faf8f1; border-radius: 8px; font-size: 12px; line-height: 1.8; }
.evidence-strip b { font-size: 13px; color: #1f1e1a; }
.judge-line { display: flex; gap: 8px; align-items: baseline; margin-top: 6px; flex-wrap: wrap; }
.history { margin-top: 24px; }
.dual-review { margin-bottom: 14px; }
.dual-title, .pair-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.dual-title { margin-bottom: 8px; }
.pair-card { margin-bottom: 10px; background: #faf8f1; }
.pair-head { justify-content: space-between; }
.pair-head b { font-size: 13px; }
.normal-mark { margin-left: 8px; font-size: 12px; color: #6b675c; }
.pair-note { padding: 8px 2px 0; }
@media (max-width: 1000px) {
  .papers { grid-template-columns: 1fr; }
  .result-stats { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .evidence-strip { grid-template-columns: 1fr; }
}
</style>
