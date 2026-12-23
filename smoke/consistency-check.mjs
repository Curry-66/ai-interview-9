/**
 * 老师反馈项：同题切题/偏题双样本 + 追问原话核对 + 历史报告重开 + 多轮一致性。
 * 运行：node smoke/consistency-check.mjs   （需后端 8081；provider 跟随后端配置）
 *
 * 说明：
 * - 临时岗位固定 5 题且只有 1 道 TECH，因此两场会话的第 1 题必然是同一道题。
 * - 同一用户同一岗位 10 秒内重复创建会命中 D4，第二场前等待 11 秒。
 * - 本脚本只创建测试账号与测试岗位，不碰真实用户数据。
 */
import { execFileSync } from 'node:child_process'
import { writeFileSync } from 'node:fs'

const API = process.env.API_BASE || 'http://127.0.0.1:8081/api/v1'
const ts = Date.now()
const email = `consistency-${ts}@test.local`
const pass = 'consistency123'
const OUT = 'docs/evidence/consistency-check.json'

const ON_TOPIC = '我负责过订单系统。MySQL 索引选型上我会用 B+树：叶子节点有序并用双向链表连接，范围查询可以顺序扫描；哈希索引只适合等值，不支持范围。InnoDB 的聚簇索引按主键组织数据，二级索引叶子存主键，回表次数由树高控制，所以 B+树矮胖能减少磁盘 IO。'
const OFF_TOPIC = '昨天中午公司楼下牛肉面排队太久，我改去便利店买了饭团。下午开会时空调有点冷，后来把外套披上才继续写周报。'

const checks = []
function check(name, ok, detail = '') {
  checks.push({ name, ok: Boolean(ok), detail })
  console.log(`${ok ? '  ✓' : '  ✗'} ${name}${detail ? ' — ' + detail : ''}`)
}

async function api(method, path, { body, token } = {}) {
  const res = await fetch(API + path, {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: 'Bearer ' + token } : {})
    },
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  let data = null
  try { data = await res.json() } catch { /* 204 */ }
  return { status: res.status, data }
}

async function wait(ms) {
  return new Promise(resolve => setTimeout(resolve, ms))
}

async function waitReport(token, sessionId) {
  // 报告异步化（2026-12-23）：真实 DeepSeek 生成 1–2 分钟，等待窗放宽到 ~2 分钟
  for (let i = 0; i < 40; i++) {
    const r = await api('GET', `/sessions/${sessionId}/report`, { token })
    if (r.status === 200 && r.data?.status === 'COMPLETED') return r
    if (r.status === 200 && r.data?.status === 'FAILED') return r
    await wait(3000)
  }
  return api('GET', `/sessions/${sessionId}/report`, { token })
}

async function runSample(token, positionId, label, content) {
  const created = await api('POST', '/sessions', { body: { positionId }, token })
  if (created.status !== 201) throw new Error(`${label} 创建会话失败: ${created.status} ${JSON.stringify(created.data)}`)
  const session = created.data
  const item = session.questionItems[0]
  let version = session.version

  const answer = await api('POST', `/sessions/${session.id}/answers`, {
    body: {
      questionItemId: item.id,
      content,
      answerToken: crypto.randomUUID(),
      clientVersion: version
    },
    token
  })
  if (answer.status >= 300) throw new Error(`${label} 答题失败: ${answer.status} ${JSON.stringify(answer.data)}`)
  version = answer.data.sessionVersion ?? version

  if (answer.data.followUpState !== 'READY') {
    const retry = await api('POST', `/sessions/${session.id}/questions/${item.id}/follow-up/retry`, { token })
    check(`${label} 追问失败后可重试并 READY`,
      retry.status === 200 && retry.data?.followUpState === 'READY',
      `state=${retry.data?.followUpState}`)
  }

  const finished = await api('POST', `/sessions/${session.id}/finish`, { token })
  check(`${label} 提前结束进入 PENDING_REPORT`,
    finished.status === 200 && finished.data?.status === 'PENDING_REPORT',
    `status=${finished.status}`)

  const generated = await api('POST', `/sessions/${session.id}/report`, { token })
  const report = generated.status === 200 && generated.data?.status === 'COMPLETED'
    ? generated : await waitReport(token, session.id)
  check(`${label} 报告生成 COMPLETED`,
    report.status === 200 && report.data?.status === 'COMPLETED',
    `status=${report.status} state=${report.data?.status}`)

  const evidence = await api('GET', `/sessions/${session.id}/evidence`, { token })
  // SessionDetail 的题单项不带 questionId；证据包才暴露题目快照 ID
  const q = evidence.data?.questions?.find(x => x.questionIndex === item.questionIndex)
  const questionId = q?.questionId ?? null
  const userRound = q?.rounds?.find(r => r.role === 'USER')
  const followRound = q?.rounds?.find(r => r.role === 'INTERVIEWER' && r.followUpIndex > 0)
  check(`${label} 证据包可展开同题原话与追问`,
    evidence.status === 200 && Boolean(q && userRound && followRound),
    `qid=${questionId} rounds=${q?.rounds?.length}`)
  check(`${label} 追问原话命中已记录`,
    Array.isArray(userRound?.quoteMatches) && typeof userRound?.quotedInNextFollowUp === 'boolean',
    `matches=${JSON.stringify(userRound?.quoteMatches || [])}`)
  if (label === '切题样本') {
    check('切题样本追问命中原话关键词',
      Boolean(userRound?.quotedInNextFollowUp && userRound.quoteMatches?.length),
      `matches=${JSON.stringify(userRound?.quoteMatches || [])}`)
  } else {
    check('偏题样本追问回到技术题而非复述生活细节',
      /B\+树|B\+ 树|InnoDB|索引/.test(followRound?.content || ''),
      `followUp=${String(followRound?.content || '').slice(0, 48)}`)
  }

  const perQ = report.data?.payload?.perQuestion?.find(x => x.questionIndex === item.questionIndex)
  return {
    label,
    sessionId: session.id,
    questionId,
    questionIndex: item.questionIndex,
    content,
    score: perQ?.score ?? null,
    comment: perQ?.comment ?? null,
    totalScore: report.data?.totalScore ?? null,
    answeredCount: report.data?.answeredCount ?? null,
    followUpContent: followRound?.content ?? null,
    quoteMatches: userRound?.quoteMatches ?? [],
    userContentRound: userRound?.content ?? null,
    evidenceStatus: evidence.status,
    reportStatus: report.data?.status ?? null
  }
}

async function main() {
  console.log('== 同题双样本与多轮一致性验证 ==')

  const admin = await api('POST', '/auth/login', { body: { email: 'admin@interview.local', password: 'admin123' } })
  check('管理员登录', admin.status === 200 && admin.data?.role === 'ADMIN', `status=${admin.status}`)
  const adminToken = admin.data?.token

  const reg = await api('POST', '/auth/register', {
    body: { email, password: pass, displayName: '双样本验证' }
  })
  check('测试账号注册', reg.status === 200 || reg.status === 201, `status=${reg.status}`)
  const token = reg.data?.token

  const position = await api('POST', '/admin/positions', {
    body: { name: `CONSISTENCY-${ts}`, description: '双样本验证专用岗位' },
    token: adminToken
  })
  check('专用岗位创建', position.status === 200 || position.status === 201, `status=${position.status}`)
  const positionId = position.data?.id

  // 5 题：TECH 仅 1 道，保证两场会话的 Q1 都是同一道题
  const questions = [
    { category: 'TECH', difficulty: 'MEDIUM', stem: '请用 B+树解释 MySQL 索引范围查询为什么比哈希索引更合适，并说明 InnoDB 页结构如何支撑它。' },
    { category: 'PROJECT', difficulty: 'MEDIUM', stem: '描述一个你做过的项目，以及你在其中的职责边界。' },
    { category: 'SCENARIO', difficulty: 'MEDIUM', stem: '线上订单查询突然变慢，你会按什么顺序排查？' },
    { category: 'BEHAVIOR', difficulty: 'EASY', stem: '讲一次你和同事意见不一致时如何推进协作的经历。' },
    { category: 'BEHAVIOR', difficulty: 'EASY', stem: '讲一次你主动补齐不确定需求的经历。' }
  ]
  for (const q of questions) {
    const created = await api('POST', '/admin/questions', {
      body: { positionId, ...q, followUpHints: ['请结合具体细节回答'] },
      token: adminToken
    })
    if (created.status >= 300) throw new Error('题目创建失败: ' + JSON.stringify(created))
  }
  check('专用岗位题库就绪（5 题，TECH 唯一）', true, `positionId=${positionId}`)

  const onTopic = await runSample(token, positionId, '切题样本', ON_TOPIC)
  await wait(11_000)
  const offTopic = await runSample(token, positionId, '偏题样本', OFF_TOPIC)

  check('两样本题目一致（同 questionId）',
    onTopic.questionId != null && onTopic.questionId === offTopic.questionId,
    `${onTopic.questionId} vs ${offTopic.questionId}`)

  // 历史报告重开：第二场完成后，重新读第一场会话、报告、证据包
  const reopenSession = await api('GET', `/sessions/${onTopic.sessionId}`, { token })
  const reopenReport = await api('GET', `/sessions/${onTopic.sessionId}/report`, { token })
  const reopenEvidence = await api('GET', `/sessions/${onTopic.sessionId}/evidence`, { token })
  check('历史会话可从入口再次打开',
    reopenSession.status === 200 && reopenSession.data?.status === 'COMPLETED',
    `status=${reopenSession.status}`)
  check('历史报告可从入口再次打开且分数不变',
    reopenReport.status === 200 && reopenReport.data?.status === 'COMPLETED'
      && reopenReport.data?.totalScore === onTopic.totalScore,
    `total=${reopenReport.data?.totalScore}`)
  check('历史证据包可从入口再次打开',
    reopenEvidence.status === 200 && reopenEvidence.data?.readiness === 'READY',
    `readiness=${reopenEvidence.data?.readiness}`)

  // R2 多轮一致性
  const consistency = await api('GET', `/me/consistency?questionId=${onTopic.questionId}`, { token })
  const line = consistency.data?.lines?.[0]
  check('R2 返回同题多轮行',
    consistency.status === 200 && line?.attemptCount === 2,
    `attempts=${line?.attemptCount}`)
  check('R2 两轮都有有效分数（未作答不进分母）',
    line?.attempts?.length === 2 && line.attempts.every(a => typeof a.score === 'number'),
    JSON.stringify(line?.attempts?.map(a => a.score)))
  check('R2 给出趋势判定（不再是单场快照）',
    ['UP', 'DOWN', 'STABLE'].includes(line?.trend),
    `trend=${line?.trend} delta=${line?.scoreDelta}`)
  check('R2 记录每轮追问次数与原话命中数',
    line?.attempts?.every(a => typeof a.followUpCount === 'number' && typeof a.quotedFollowUpCount === 'number'),
    JSON.stringify(line?.attempts?.map(a => ({ fup: a.followUpCount, quoted: a.quotedFollowUpCount }))))

  const disabled = await api('PUT', `/admin/positions/${positionId}`, {
    body: { enabled: false },
    token: adminToken
  })
  check('测试岗位停用（可识别，不污染正式岗位列表）',
    disabled.status === 200,
    `status=${disabled.status}`)

  const gitShort = execFileSync('git', ['rev-parse', '--short', 'HEAD'], { encoding: 'utf8', cwd: process.cwd() }).trim()
  const evidence = {
    generatedAt: new Date().toISOString(),
    api: API,
    version: gitShort,
    account: email.replace(/\d+/, '***'),
    positionId,
    questionId: onTopic.questionId,
    inputs: { onTopic: ON_TOPIC, offTopic: OFF_TOPIC },
    samples: [onTopic, offTopic],
    historyReopen: {
      sessionStatus: reopenSession.data?.status,
      reportStatus: reopenReport.data?.status,
      totalScore: reopenReport.data?.totalScore,
      evidenceReadiness: reopenEvidence.data?.readiness
    },
    consistency: {
      summary: consistency.data?.summary,
      line: line || null
    },
    checks,
    rerun: 'node smoke/consistency-check.mjs'
  }
  writeFileSync(OUT, JSON.stringify(evidence, null, 2) + '\n')
  console.log(`\n证据已写入 ${OUT}`)

  const failed = checks.filter(c => !c.ok)
  console.log(`\n结果：${checks.length - failed.length} 通过 / ${failed.length} 失败`)
  if (failed.length) {
    failed.forEach(c => console.log('  - ' + c.name + (c.detail ? ' — ' + c.detail : '')))
    process.exit(1)
  }
  console.log('CONSISTENCY-CHECK-OK ✅')
}

main().catch(e => { console.error('CONSISTENCY-FAIL:', e.message); process.exit(1) })
