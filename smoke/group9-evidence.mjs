/**
 * 第九组 P1–P4 真实运行证据生成（只调用公开 HTTP API，不直接改库）。
 * 运行：node smoke/group9-evidence.mjs   （需后端已启动；默认 http://localhost:8081）
 * 输出：docs/evidence/group9/*.json
 *
 * 覆盖：P1 三任务盲评（匿名卷→逐题覆盖→揭晓/重评）、P2 同能力匿名复答对照、
 *       P3 显式跨轮改口→作废链→真实报告轮次/kbRefs、P4 报告引用池与逐编号轮次映射。
 * P2 一周排期、P3 失败重试/SSE 超时为时间或故障注入场景，见 JUnit 行为测试与验证记录。
 */
import { execFileSync } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import { mkdirSync, writeFileSync } from 'node:fs'

const API = process.env.API_BASE || 'http://localhost:8081/api/v1'
const OUT = 'docs/evidence/group9'
const PROVIDER = process.env.EVIDENCE_PROVIDER || 'unknown'
mkdirSync(OUT, { recursive: true })

let passed = 0
function check(name, cond, detail = '') {
  if (!cond) throw new Error(`证据断言失败：${name}${detail ? ' — ' + detail : ''}`)
  passed++
  console.log(`  ✓ ${name}`)
}
async function api(method, path, { token, body } = {}) {
  const res = await fetch(API + path, {
    method,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  let data = null
  try { data = await res.json() } catch { /* 204 */ }
  return { status: res.status, data }
}
function ok(res, label, allowed = [200, 201]) {
  if (!allowed.includes(res.status)) {
    throw new Error(`${label} 失败 status=${res.status} body=${JSON.stringify(res.data)}`)
  }
  return res.data
}
function write(name, value) {
  const file = `${OUT}/${name}`
  writeFileSync(file, JSON.stringify(value, null, 2) + '\n')
  console.log(`  ↳ ${file}`)
}
const ts = Date.now()
const gitCommit = execFileSync('git', ['rev-parse', '--short', 'HEAD'], { encoding: 'utf8' }).trim()
const meta = () => ({ generatedAt: new Date().toISOString(), api: API, gitCommit, provider: PROVIDER })

async function login(email, password) {
  return ok(await api('POST', '/auth/login', { body: { email, password } }), '登录')
}
async function register(prefix) {
  const email = `${prefix}-${ts}@evidence.local`
  const res = await api('POST', '/auth/register', {
    body: { email, password: 'evidence12345', displayName: '第九组证据账号' }
  })
  return { token: ok(res, '注册').token, email }
}

// ==================== P1 三任务匿名盲评 ====================
async function evidenceP1(adminToken) {
  console.log('\nP1 三任务盲评')
  const position = ok(await api('POST', '/admin/positions', {
    token: adminToken,
    body: { name: `第九组证据岗位-${ts}`, description: 'P1 三任务盲评虚构岗位：数据库、Spring/JVM、高并发排查' }
  }), '创建证据岗位')
  const pid = position.id
  const createQ = async (category, stem, hints) => ok(await api('POST', '/admin/questions', {
    token: adminToken,
    body: { positionId: pid, category, difficulty: 'MEDIUM', stem, followUpHints: hints }
  }), '创建证据题目')
  // 普通对照卷：先创建、不命中 JD 关键词，仅第一题带能力标注
  const normalTech = await createQ('TECH', '请用一个生活例子解释：为什么按顺序排列的数据更适合做范围查找？', ['有序性', '范围查找'])
  await createQ('PROJECT', '介绍一次你参加过的校园志愿活动，以及你承担的部分。', ['职责'])
  await createQ('SCENARIO', '如果原定行程突然改变，你会按什么顺序调整？', ['优先级'])
  await createQ('BEHAVIOR', '请讲一次你接受他人不同意见的经历。', ['倾听'])
  await createQ('TECH', '你平时怎样检查一份清单是否遗漏？', ['核对'])
  // 定制候选：题干命中 V12 JD 关键词
  const qa = await createQ('TECH', 'MySQL 索引与事务隔离级别如何配合，避免并发写入异常？', ['MVCC', '间隙锁'])
  const qb = await createQ('TECH', 'Spring 声明式事务在哪些边界会失效，JVM 代理机制如何影响它？', ['代理', '自调用'])
  const qc = await createQ('SCENARIO', '高并发下的消息队列如何做限流与熔断，保证系统稳定？', ['可靠', '降级'])
  const qd = await createQ('TECH', 'MySQL 联合索引为什么会出现索引失效，如何用执行计划验证？', ['最左前缀', 'EXPLAIN'])
  const qe = await createQ('TECH', 'JVM 频繁 Full GC 与高并发请求叠加时，如何做性能优化？', ['GC', '停顿'])
  const jdText = '招聘 Java 后端工程师：精通 MySQL 索引与事务，熟悉 Spring 事务、JVM 性能优化、高并发、消息队列、限流与熔断。'
  ok(await api('PUT', `/admin/positions/${pid}/jd`, { token: adminToken, body: { jdText } }), '录入 JD')

  const tasks = [
    { code: 'DB-INDEX', name: '数据库与索引设计', description: '索引结构、事务隔离与锁范围', rubricPoints: ['索引结构选型与适用场景', '事务隔离与并发异常定位', '锁范围/幻读治理的证据'] },
    { code: 'SPRING-JVM', name: 'Spring 与 JVM 工程实践', description: '事务边界、代理机制与垃圾回收', rubricPoints: ['Spring 代理与事务失效边界', 'JVM 内存晋升与 GC 取舍', '问题定位手段与验证'] },
    { code: 'TROUBLESHOOT', name: '线上排查与高并发', description: '高并发下的消息可靠与限流熔断', rubricPoints: ['先隔离影响面与定观测指标', '沿链路定位消息/流量问题', '给出止损、降级与防复发'] }
  ]
  const tagMap = {
    [qa.id]: ['DB-INDEX', 'BPLUS-TXN'],
    [qb.id]: ['SPRING-JVM', 'TXN-PROXY'],
    [qc.id]: ['TROUBLESHOOT', 'MQ-FLOOD'],
    [qd.id]: ['DB-INDEX', 'LEFTMOST'],
    [qe.id]: ['SPRING-JVM', 'GC-PAUSE'],
    [normalTech.id]: ['DB-INDEX', 'NORMAL-BASIC']
  }
  const saved = ok(await api('PUT', `/admin/positions/${pid}/competencies`, {
    token: adminToken,
    body: {
      competencies: tasks.map((t, i) => ({ ...t, sortOrder: i + 1 })),
      questions: Object.entries(tagMap).map(([questionId, [competencyCode, variantGroup]]) => ({
        questionId: Number(questionId), competencyCode, variantGroup
      }))
    }
  }), '保存能力标注')
  check('三项岗位任务已固化', saved.competencies?.length === 3, `n=${saved.competencies?.length}`)

  const paper = ok(await api('GET', `/admin/positions/${pid}/blind-review`, { token: adminToken }), '生成匿名卷')
  check('匿名卷 A/B 同题量 5 道', paper.paperA.questions.length === 5 && paper.paperB.questions.length === 5)
  check('生成阶段不泄露来源', paper.revealed === false && !('paperASource' in paper) && !('paperBSource' in paper))
  const recordsBefore = ok(await api('GET', `/admin/positions/${pid}/blind-review/records`, { token: adminToken }), '盲评历史')
  const before = recordsBefore.find(r => r.id === paper.reviewId)
  check('提交前历史记录也不泄露来源', before && !before.revealed && before.paperASource == null && before.paperBSource == null)

  const taskCodes = new Set(tasks.map(t => t.code))
  const judgments = []
  for (const ap of [paper.paperA, paper.paperB]) {
    for (const q of ap.questions) {
      const tag = tagMap[q.questionId]
      judgments.push({
        paper: ap.label, questionId: q.questionId,
        coveredCodes: tag && taskCodes.has(tag[0]) ? [tag[0]] : []
      })
    }
  }
  const result = ok(await api('POST', `/admin/positions/${pid}/blind-review?reviewId=${paper.reviewId}`, {
    token: adminToken, body: { judgments }
  }), '提交盲评')
  check('定制卷覆盖 3 项任务、普通卷覆盖 1 项', result.customCovered === 3 && result.normalCovered === 1)
  check('定制卷遗漏更少且两卷无重题', result.coverageDelta === 2 && result.normalMissedTaskCount === 2 && result.customMissedTaskCount === 0 && result.duplicateCount === 0)
  check('每条覆盖都有具体题号与题干', result.coverage.every(c => c.normalCovered === 0 || c.normalEvidence.length > 0) && result.coverage.every(c => c.customCovered === 0 || c.customEvidence.length > 0))
  check('揭晓后标注 V12 JD 命中关键词', result.jdEvidence?.length === 5 && result.jdEvidence.every(e => e.hits.length > 0))
  const overwrite = await api('POST', `/admin/positions/${pid}/blind-review?reviewId=${paper.reviewId}`, { token: adminToken, body: { judgments } })
  check('已揭晓记录不可覆盖', overwrite.status === 409 && overwrite.data?.code === 'BLIND_REVIEW_ALREADY_SUBMITTED')
  const recordsAfter = ok(await api('GET', `/admin/positions/${pid}/blind-review/records`, { token: adminToken }), '盲评历史')
  write('p1-blind-review.json', {
    ...meta(), position: { id: pid, name: position.name, description: position.description }, jdText,
    taskDefinitions: tasks, questionCount: 10, tagMap,
    anonymousPaper: { reviewId: paper.reviewId, pairFingerprint: paper.pairFingerprint, tasks: paper.tasks, paperA: paper.paperA, paperB: paper.paperB },
    hiddenBeforeReveal: { revealed: before.revealed, paperASource: before.paperASource, paperBSource: before.paperBSource },
    judgments, reveal: result, recordsAfterReveal: recordsAfter.map(r => ({ id: r.id, reviewerId: r.reviewerId, revealed: r.revealed, pairFingerprint: r.pairFingerprint, coverageDelta: r.summary?.coverageDelta }))
  })
}

// ==================== P2 同能力匿名复答对照 ====================
async function evidenceP2() {
  console.log('\nP2 匿名复答对照')
  const user = await register('group9-p2')
  const groups = ok(await api('GET', '/positions/1/variants', { token: user.token }), '读取变式题组')
  const g = groups.find(x => x.variants.length >= 2)
  const q1 = g.variants[0]
  const q2 = g.variants.find(x => x.variantGroup !== q1.variantGroup)
  const firstAnswer = '首答：我知道 InnoDB 索引底层用 B+ 树，叶子节点有序并保存数据，所以范围查询是顺序扫描；但事务隔离和锁这块我只能背出定义。'
  const variantAnswer = '变式复答：换到可重复读下的间隙锁场景，我会先看查询走的是快照读还是当前读，再用临键锁范围解释为什么能阻止其他事务插入，以及什么时候会退化成记录锁。'
  const created = ok(await api('POST', '/me/answer-comparisons', {
    token: user.token,
    body: {
      positionId: 1, competencyCode: g.competencyCode,
      firstQuestionId: q1.questionId, variantQuestionId: q2.questionId,
      firstAnswer, variantAnswer
    }
  }), '创建匿名对照')
  check('创建后只返回 A/B 匿名答案', created.status === 'PENDING' && created.firstQuestionId == null && created.answerASource == null && created.answerA && created.answerB)
  const aIsFirst = created.answerA.includes('首答：')
  const rubric = created.rubricPoints
  const judgments = rubric.map((point, i) => {
    const firstHit = i < rubric.length - 1
    const variantHit = i >= 1
    return { point, ...(aIsFirst ? { hitA: firstHit, hitB: variantHit } : { hitA: variantHit, hitB: firstHit }) }
  })
  const reviewed = ok(await api('POST', `/me/answer-comparisons/${created.id}/review`, {
    token: user.token,
    body: {
      pointJudgments: judgments, verdict: 'TRANSFER',
      explanation: '首答能把 B+ 树结构讲清楚，但事务锁治理是空白；一周后换到完全不同的间隙锁业务背景，复答仍能按“隔离级别→读类型→锁范围→并发异常”的同一组要点解释清楚，并说明了锁退化边界，因此判定为迁移应用而不是复述原题。'
    }
  }), '提交盲评')
  check('揭晓后回填首答缺失要点与复答命中要点', reviewed.status === 'REVEALED' && reviewed.missingPoints.length === 1 && reviewed.keptPoints.length === rubric.length - 1)
  check('复答题与原题同能力且不同变式组', reviewed.competencyCode === g.competencyCode && reviewed.firstQuestionId === q1.questionId && reviewed.variantQuestionId === q2.questionId)
  const overwrite = await api('POST', `/me/answer-comparisons/${created.id}/review`, {
    token: user.token, body: { pointJudgments: judgments, verdict: 'MEMORIZED', explanation: '覆盖测试' }
  })
  check('已揭晓对照不可覆盖', overwrite.status === 409 && overwrite.data?.code === 'COMPARISON_ALREADY_REVIEWED')
  write('p2-comparison.json', {
    ...meta(), positionId: 1, competencyCode: g.competencyCode, competencyName: g.competencyName,
    firstQuestion: q1, variantQuestion: q2, sharedRubric: rubric,
    anonymousBeforeReveal: created, blindPointJudgments: judgments, reveal: reviewed
  })
}

// ==================== P3 跨轮改口 → 报告证据 ====================
async function evidenceP3() {
  console.log('\nP3 跨轮改口与报告证据')
  const user = await register('group9-p3')
  const groups = ok(await api('GET', '/positions/1/variants', { token: user.token }), '读取变式题组')
  const q = groups.flatMap(g => g.variants).find(x => x.stem.includes('InnoDB'))
  check('定位到 P3 专用 Tech 题', Boolean(q))
  const session = ok(await api('POST', '/sessions', {
    token: user.token,
    body: { positionId: 1, mode: 'SPECIAL', focusCategory: q.category, variantQuestionIds: [q.questionId] }
  }), '创建 P3 会话')
  const item = session.questionItems[0]
  const firstText = '我负责生产环境的部署与发布流程，包括上线窗口安排和回滚预案。'
  const first = ok(await api('POST', `/sessions/${session.id}/answers`, {
    token: user.token,
    body: { questionItemId: item.id, content: firstText, answerToken: randomUUID(), clientVersion: session.version, correctsPrevious: false }
  }), '首答提交')
  check('首答后已有一轮 AI 追问', first.followUpState === 'READY' && Boolean(first.followUpContent))
  const fresh = ok(await api('GET', `/sessions/${session.id}`, { token: user.token }), '读取会话版本')
  const correctionText = '澄清一下：我只参与测试与回归，并不负责部署，也不负责发布回滚。'
  const second = ok(await api('POST', `/sessions/${session.id}/answers`, {
    token: user.token,
    body: { questionItemId: item.id, content: correctionText, answerToken: randomUUID(), clientVersion: fresh.version, correctsPrevious: true }
  }), '更正轮提交')
  check('显式更正不再多开一轮追问', second.followUpState == null)
  const detail = ok(await api('GET', `/sessions/${session.id}`, { token: user.token }), '读取更正后会话')
  const rounds = detail.questionItems[0].rounds
  const oldAnswer = rounds.find(r => r.seq === 1)
  const oldFollowUp = rounds.find(r => r.seq === 2)
  const correction = rounds.find(r => r.seq === 3)
  check('旧 USER 与旧追问都标 SUPERSEDED', oldAnswer.evidenceStatus === 'SUPERSEDED' && oldFollowUp.evidenceStatus === 'SUPERSEDED' && oldAnswer.supersededBySeq === 3 && oldFollowUp.supersededBySeq === 3)
  check('更正轮为 VALID 且指向旧轮 seq=1', correction.evidenceStatus === 'VALID' && correction.supersedesSeq === 1 && correction.revisionNote.includes('跨轮改口'))
  check('轮次总数固定为 4，不多出悬空轮', rounds.length === 4)
  if (detail.status === 'IN_PROGRESS') ok(await api('POST', `/sessions/${session.id}/finish`, { token: user.token }), '结束会话')
  // 真实 LLM 偶发返回不可解析的总分时，后端按 C3 将同一报告行置 FAILED；此处按产品能力显式同会话重试
  let report = null
  const reportAttempts = []
  for (let attempt = 1; attempt <= 3; attempt++) {
    ok(await api('POST', `/sessions/${session.id}/report`, { token: user.token }), '触发报告')
    for (let i = 0; i < 180; i++) {
      const r = await api('GET', `/sessions/${session.id}/report`, { token: user.token })
      if (r.data?.status === 'COMPLETED' || r.data?.status === 'FAILED') { report = r.data; break }
      await new Promise(resolve => setTimeout(resolve, 1000))
    }
    reportAttempts.push({ attempt, status: report?.status, failReason: report?.payload?.failReason || null })
    if (report?.status === 'COMPLETED') break
  }
  check('报告生成 COMPLETED', report?.status === 'COMPLETED', `status=${report?.status}`)
  const payload = report.payload
  const evidenceRounds = payload.evidenceRounds || []
  const byKey = Object.fromEntries(evidenceRounds.map(r => [r.roundKey, r]))
  check('报告固化 Q1-R1/R2 作废与 Q1-R3 有效', byKey['Q1-R1']?.evidenceStatus === 'SUPERSEDED' && byKey['Q1-R2']?.evidenceStatus === 'SUPERSEDED' && byKey['Q1-R3']?.evidenceStatus === 'VALID')
  const firstQ = payload.perQuestion.find(q => q.questionIndex === 1)
  check('逐题评分只回指有效更正轮', Array.isArray(firstQ.validRoundKeys) && firstQ.validRoundKeys.includes('Q1-R3') && !firstQ.validRoundKeys.includes('Q1-R1'))
  check('kbRefs 逐编号映射到轮次且每条有有效轮次', Array.isArray(payload.kbEvidence) && payload.kbEvidence.length > 0 && payload.kbEvidence.every(e => e.inPool && e.validRoundKeys.length > 0))
  check('旧结论不再进入有效轮次上下文', !evidenceRounds.filter(r => r.evidenceStatus === 'VALID').some(r => (r.content || '').includes('我负责生产环境')))

  write('p3-correction.json', {
    ...meta(), positionId: 1, sessionId: session.id, question: q,
    modelMode: PROVIDER, firstAnswer: firstText, correctionAnswer: correctionText,
    firstAnswerResult: { followUpState: first.followUpState, followUpContent: first.followUpContent },
    roundsAfterCorrection: rounds, reportAttempts,
    report: { status: report.status, totalScore: report.totalScore, answeredCount: report.answeredCount, payload }
  })
  return { report, q }
}

// ==================== P4 从真实报告抽取检索证据 ====================
function evidenceP4(p3) {
  console.log('\nP4 报告引用池证据')
  const payload = p3.report.payload
  const cited = new Set()
  for (const dim of Object.values(payload.contentScores || {})) for (const ref of dim.kbRefs || []) cited.add(ref)
  for (const p of payload.plan || []) if (p.kbRef) cited.add(p.kbRef)
  for (const q of payload.perQuestion || []) for (const ref of q.kbRefs || []) cited.add(ref)
  const mapped = new Set((payload.kbEvidence || []).map(e => e.code))
  check('所有实际引用 kbRefs 都在 kbEvidence 映射中', [...cited].every(c => mapped.has(c)))
  check('报告 kbRefs 全部带有效轮次，池外编号已被过滤', (payload.kbEvidence || []).every(e => e.inPool === true && e.validRoundKeys.length > 0))
  write('p4-report-retrieval.json', {
    ...meta(), sessionId: p3.report.sessionId, modelMode: PROVIDER,
    citedKbRefs: [...cited], kbEvidence: payload.kbEvidence, retryRecovery: payload.retryRecovery,
    note: 'IDF 权重、同义召回、分类硬过滤的数值/排序断言见 JUnit KnowledgeRetrieverTest 与 CompetencyFlowTest.p4*。'
  })
}

async function main() {
  const admin = await login('admin@interview.local', 'admin123')
  await evidenceP1(admin.token)
  await evidenceP2()
  const p3 = await evidenceP3()
  evidenceP4(p3)
  write('summary.json', {
    ...meta(), assertionsPassed: passed,
    files: ['p1-blind-review.json', 'p2-comparison.json', 'p3-correction.json', 'p4-report-retrieval.json'],
    junitEvidence: [
      'CompetencyFlowTest.p1BlindReviewWithThreeTasksAndTraceableEvidence',
      'CompetencyFlowTest.p1RejectsCoverageClaimPointingOutsidePaper',
      'CompetencyFlowTest.p2AnonymousComparisonRevealsMissingAndKeptPoints',
      'CompetencyFlowTest.p2SessionAnswersCanBeImportedAnonymously',
      'CompetencyFlowTest.p2ReviewQueuePrefersVariantAfterInterval',
      'CompetencyFlowTest.p3CrossRoundCorrectionSupersedesOldClaimAndFollowUp',
      'CompetencyFlowTest.p3FailedFollowUpRetriesSameRoundAndReportsRecovery',
      'CompetencyFlowTest.p3SseTimeoutMarksSameRoundFailedWithoutNewRound',
      'CompetencyFlowTest.p4IdfCategoryAndSynonymRecall',
      'CompetencyFlowTest.p4ReportPoolIsBoundedAndEveryRefHasValidRound',
      'KnowledgeRetrieverTest.rareTermOutranksCommonTermByWeight',
      'KnowledgeRetrieverTest.synonymPhrasesShareCanonicalToken',
      'KnowledgeRetrieverTest.categoryNeverFallsBackToOtherCategories',
      'KnowledgeRetrieverTest.topKLimitAndStableTieBreak'
    ]
  })
  console.log(`\n证据生成完成：${passed} 条断言全部通过 ✅`)
}
main().catch(err => { console.error(err.stack || err); process.exit(1) })
