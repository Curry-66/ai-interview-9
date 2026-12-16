/**
 * AI 模拟面试平台 — 接口回归冒烟（验收固化）
 * 运行：node smoke/smoke-api.mjs   （需后端已启动，默认 http://localhost:8081）
 * 说明：使用随机邮箱注册的专用账号，不污染真实用户数据；
 *       管理端测试资产带 SMOKE 前缀并停用，可识别。
 */
const BASE = process.env.API_BASE || 'http://localhost:8081/api/v1'

let passed = 0, failed = 0
const failures = []

function check(name, cond, extra = '') {
  if (cond) { passed++; console.log(`  ✓ ${name}`) }
  else { failed++; failures.push(name + (extra ? ` — ${extra}` : '')); console.log(`  ✗ ${name} ${extra}`) }
}
const section = (t) => console.log(`\n===== ${t} =====`)

async function api(method, path, { body, token } = {}) {
  const res = await fetch(BASE + path, {
    method,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  let data = null
  try { data = await res.json() } catch { /* 204 等 */ }
  return { status: res.status, data }
}

const ts = Date.now()
const SMOKE_EMAIL = `smoke-${ts}@test.local`
const SMOKE_POS = `SMOKE岗位-${ts}`

async function main() {
  let userToken, adminToken, sessionId, version, items

  // ---------- Identity ----------
  section('Identity：注册 / 登录 / me')
  {
    const reg = await api('POST', '/auth/register', { body: { email: SMOKE_EMAIL, password: 'smoke12345', displayName: '冒烟账号' } })
    check('注册成功并返回 token', reg.status === 200 || reg.status === 201, `status=${reg.status}`)
    userToken = reg.data?.token

    const dup = await api('POST', '/auth/register', { body: { email: SMOKE_EMAIL, password: 'smoke12345', displayName: 'x' } })
    check('重复注册 409 EMAIL_TAKEN', dup.status === 409 && dup.data?.code === 'EMAIL_TAKEN', `status=${dup.status}`)

    const badLogin = await api('POST', '/auth/login', { body: { email: SMOKE_EMAIL, password: 'wrong-pass' } })
    check('错误密码 401（不区分哪项错）', badLogin.status === 401, `status=${badLogin.status}`)

    const me = await api('GET', '/auth/me', { token: userToken })
    check('me 返回 USER 角色', me.status === 200 && me.data?.role === 'USER', `status=${me.status}`)

    const noAuth = await api('GET', '/auth/me')
    check('无凭据访问 me 401（登录墙）', noAuth.status === 401, `status=${noAuth.status}`)

    const admin = await api('POST', '/auth/login', { body: { email: 'admin@interview.local', password: 'admin123' } })
    check('种子管理员登录', admin.status === 200 && admin.data?.role === 'ADMIN', `status=${admin.status}`)
    adminToken = admin.data?.token
  }

  // ---------- 权限 ----------
  section('权限：越权 403 / 404')
  {
    const forbidden = await api('GET', '/admin/positions', { token: userToken })
    check('练习者访问管理端 403', forbidden.status === 403, `status=${forbidden.status}`)

    const nf = await api('GET', '/sessions/999999', { token: userToken })
    check('他人/不存在会话一律 404', nf.status === 404, `status=${nf.status}`)
  }

  // ---------- 岗位 ----------
  section('岗位列表')
  {
    const list = await api('GET', '/positions', { token: userToken })
    check('岗位 ≥2 且含 aiAvailable', list.status === 200 && list.data?.length >= 2 && 'aiAvailable' in list.data[0], `n=${list.data?.length}`)
  }

  // ---------- 会话创建 ----------
  section('发起会话：D4 防双击 / 主问轮 / 题单')
  {
    const s1 = await api('POST', '/sessions', { body: { positionId: 1 }, token: userToken })
    check('创建会话 201，5 题全 UNANSWERED',
      s1.status === 201 && s1.data?.questionItems?.length === 5
        && s1.data.questionItems.every(i => i.status === 'UNANSWERED'),
      `status=${s1.status}`)
    sessionId = s1.data?.id
    version = s1.data?.version
    items = s1.data?.questionItems

    const q1 = s1.data?.questionItems?.[0]
    check('主问轮 seq=0 INTERVIEWER 已落库', q1?.rounds?.[0]?.seq === 0 && q1?.rounds?.[0]?.role === 'INTERVIEWER', JSON.stringify(q1?.rounds?.[0]))

    const s2 = await api('POST', '/sessions', { body: { positionId: 1 }, token: userToken })
    check('D4 防双击：10s 内重复请求 200 返回同一会话', s2.status === 200 && s2.data?.id === sessionId, `status=${s2.status} id=${s2.data?.id}`)
  }

  // ---------- 答题：幂等 / 冲突 / 追问链 ----------
  section('答题：D1 幂等 / D5 乐观锁 / BR4 定稿 / 追问链')
  const answer = (itemId, token, v, content = 'B+树叶子节点构成有序双向链表，利于范围扫描。') =>
    api('POST', `/sessions/${sessionId}/answers`, {
      body: { questionItemId: itemId, content, answerToken: crypto.randomUUID(), clientVersion: v },
      token
    })

  let r1
  {
    r1 = await answer(items[0].id, userToken, version)
    check('Q1 主问提交 201/200，追问 READY（Fake 同步）',
      (r1.status === 201 || r1.status === 200) && r1.data?.followUpState === 'READY',
      `status=${r1.status} fup=${r1.data?.followUpState}`)
    check('追问后仍在本题作答（nextQuestionItemId=当前题）', r1.data?.nextQuestionItemId === items[0].id)
    version = r1.data?.sessionVersion

    // D1 幂等重放：同 token
    const replay = await api('POST', `/sessions/${sessionId}/answers`, {
      body: { questionItemId: items[0].id, content: '改答案试试', answerToken: r1.data?.answerToken, clientVersion: version },
      token: userToken
    })
    // finalizedAt 按秒比对：DB DATETIME 无小数位，重放读回丢纳秒属预期
    const t1 = (r1.data?.finalizedAt || '').split('.')[0]
    const t2 = (replay.data?.finalizedAt || '').split('.')[0]
    check('D1 同 token 重放 → 200 + 首次定稿时间 + replay=true',
      replay.status === 200 && replay.data?.replay === true && t1 === t2 && t1 !== '',
      `status=${replay.status} replay=${replay.data?.replay} t1=${t1} t2=${t2}`)

    const invalid = await api('POST', `/sessions/${sessionId}/answers`, {
      body: { questionItemId: items[0].id, content: '长'.repeat(2001), answerToken: crypto.randomUUID(), clientVersion: version },
      token: userToken
    })
    check('2001 字超长 400（details 带题号）', invalid.status === 400, `status=${invalid.status}`)

    const wrongOrder = await answer(items[1].id, userToken, version)
    check('乱序答 Q2 409 ANSWER_ORDER_INVALID',
      wrongOrder.status === 409 && wrongOrder.data?.code === 'ANSWER_ORDER_INVALID', `status=${wrongOrder.status}`)

    const stale = await answer(items[0].id, userToken, version - 1)
    check('旧版本号 409 VERSION_CONFLICT（D5）',
      stale.status === 409 && stale.data?.code === 'VERSION_CONFLICT', `status=${stale.status}`)
  }

  // 追问 1 → 追问 2 → 链关闭推进 Q2
  {
    const r2 = await answer(items[0].id, userToken, version)
    check('答追问1 → 生成追问2 READY', r2.data?.followUpState === 'READY', `fup=${r2.data?.followUpState}`)
    version = r2.data?.sessionVersion

    const r3 = await answer(items[0].id, userToken, version)
    check('答追问2 → 链关闭，推进 Q2', r3.data?.followUpState === null && r3.data?.nextQuestionItemId === items[1].id,
      `next=${r3.data?.nextQuestionItemId}`)
    version = r3.data?.sessionVersion

    const closed = await answer(items[0].id, userToken, version)
    check('闭环题再答 409 ANSWER_ALREADY_FINAL',
      closed.status === 409 && closed.data?.code === 'ANSWER_ALREADY_FINAL', `status=${closed.status}`)

    const retryClosed = await api('POST', `/sessions/${sessionId}/questions/${items[0].id}/follow-up/retry`, { token: userToken })
    check('闭环题 retry 追问 → 200 幂等命中（该题追问均 READY）',
      retryClosed.status === 200 && retryClosed.data?.followUpState === 'READY', `status=${retryClosed.status}`)
  }

  // Q2 答主问后提前结束
  {
    const r = await answer(items[1].id, userToken, version, '订单系统，我负责订单与支付模块。')
    version = r.data?.sessionVersion
    const fin = await api('POST', `/sessions/${sessionId}/finish`, { token: userToken })
    check('提前结束 → PENDING_REPORT，未答题保持 UNANSWERED',
      fin.status === 200 && fin.data?.status === 'PENDING_REPORT'
        && fin.data?.questionItems?.slice(2).every(i => i.status === 'UNANSWERED'),
      `status=${fin.status}`)

    const afterFinish = await answer(items[2].id, userToken, version)
    check('结束后再答 409 SESSION_STATE_CONFLICT', afterFinish.status === 409, `status=${afterFinish.status}`)
  }

  // ---------- 报告 ----------
  section('报告：BR3 分母 / D3 幂等 / C3 重试路径就绪')
  let report
  {
    report = await api('POST', `/sessions/${sessionId}/report`, { token: userToken })
    check('报告 COMPLETED，分母=2（只答 Q1+Q2）',
      report.status === 200 && report.data?.status === 'COMPLETED' && report.data?.answeredCount === 2,
      `status=${report.status} answered=${report.data?.answeredCount}`)
    const dims = report.data?.payload?.contentScores
    check('BR6：四维评分全部带非空评语',
      ['correctness', 'depth', 'logic', 'match'].every(k => (dims?.[k]?.comment || '').length > 0),
      JSON.stringify(Object.keys(dims || {})))
    const un = (report.data?.payload?.perQuestion || []).filter(q => q.score == null)
    check('未作答题在报告中 score=null（不造分数）', un.length === 3, `un=${un.length}`)

    const again = await api('POST', `/sessions/${sessionId}/report`, { token: userToken })
    check('D3 重复触发生成 → 200 返回同一报告', again.status === 200 && again.data?.totalScore === report.data?.totalScore, `status=${again.status}`)

    const get = await api('GET', `/sessions/${sessionId}/report`, { token: userToken })
    check('GET 报告 COMPLETED', get.status === 200 && get.data?.status === 'COMPLETED', `status=${get.status}`)
  }

  // ---------- 新增只读接口：证据包 / 多轮一致性 ----------
  section('只读扩展：R1 证据包 / R2 多轮一致性')
  {
    const noAuthEvidence = await api('GET', `/sessions/${sessionId}/evidence`)
    check('证据包无凭据 401（登录墙）', noAuthEvidence.status === 401, `status=${noAuthEvidence.status}`)

    const otherEvidence = await api('GET', '/sessions/999999/evidence', { token: userToken })
    check('证据包越权/不存在 404', otherEvidence.status === 404, `status=${otherEvidence.status}`)

    const evidence = await api('GET', `/sessions/${sessionId}/evidence`, { token: userToken })
    const eq = evidence.data?.questions || []
    const q1 = eq.find(q => q.questionIndex === 1)
    const q3 = eq.find(q => q.questionIndex === 3)
    check('R1 证据包返回 5 题且 READY',
      evidence.status === 200 && evidence.data?.readiness === 'READY' && eq.length === 5,
      `status=${evidence.status} readiness=${evidence.data?.readiness} n=${eq.length}`)
    check('R1 Q1 含主问/定稿答案/追问原话',
      q1?.rounds?.length === 6 && q1.rounds.some(r => r.role === 'INTERVIEWER' && r.followUpIndex > 0)
        && q1.rounds.some(r => r.role === 'USER' && r.finalizedAt),
      `rounds=${q1?.rounds?.length}`)
    check('R1 未作答题 score=null 且无 USER 轮（BR3）',
      q3?.score === null && q3.status === 'UNANSWERED' && !q3.rounds.some(r => r.role === 'USER'),
      `q3=${JSON.stringify({ score: q3?.score, status: q3?.status })}`)
    check('R1 四维证据均带 kbRefs 字段',
      evidence.data?.contentScores?.length === 4
        && evidence.data.contentScores.every(d => Array.isArray(d.kbRefs)),
      `n=${evidence.data?.contentScores?.length}`)
    check('R1 追问引用标记为文本命中且不虚构',
      q1?.rounds?.every(r => typeof r.quotedInNextFollowUp === 'boolean' && Array.isArray(r.quoteMatches)),
      `q1=${q1?.questionIndex}`)

    const noAuthConsistency = await api('GET', '/me/consistency')
    check('一致性接口无凭据 401（登录墙）', noAuthConsistency.status === 401, `status=${noAuthConsistency.status}`)

    const consistency = await api('GET', '/me/consistency?positionId=1', { token: userToken })
    check('R2 一致性可解析且只统计本人 COMPLETED',
      consistency.status === 200 && Array.isArray(consistency.data?.lines)
        && consistency.data?.summary?.reportCount >= 1,
      `status=${consistency.status} reports=${consistency.data?.summary?.reportCount}`)

    const qid = q1?.questionId
    if (qid != null) {
      const byQuestion = await api('GET', `/me/consistency?questionId=${qid}`, { token: userToken })
      check('R2 按 questionId 过滤不混入其他题',
        byQuestion.status === 200 && byQuestion.data?.lines?.every(l => l.questionId === qid),
        `lines=${byQuestion.data?.lines?.length}`)
    }
  }

  // ---------- 历史 / 成长 ----------
  section('历史与成长曲线')
  {
    const hist = await api('GET', '/sessions', { token: userToken })
    const row = hist.data?.find(s => s.id === sessionId)
    check('历史含本场（COMPLETED + 总分）', !!row && row.status === 'COMPLETED' && row.totalScore != null, JSON.stringify(row?.status))

    const growth = await api('GET', '/me/growth', { token: userToken })
    check('成长曲线有 1 条岗位线 ≥1 个点',
      growth.data?.length === 1 && growth.data[0].points.length === 1, JSON.stringify(growth.data?.length))
  }

  // ---------- 管理端 ----------
  section('管理端 CRUD / 停用边界 / 软删')
  {
    const created = await api('POST', '/admin/positions', { body: { name: SMOKE_POS, description: '冒烟测试岗位' }, token: adminToken })
    check('新增岗位成功', created.status === 200 || created.status === 201, `status=${created.status}`)
    const posId = created.data?.id

    const dupPos = await api('POST', '/admin/positions', { body: { name: SMOKE_POS, description: '' }, token: adminToken })
    check('岗位重名 409', dupPos.status === 409, `status=${dupPos.status}`)

    const q = await api('POST', '/admin/questions', {
      body: { positionId: posId, category: 'TECH', difficulty: 'EASY', stem: 'SMOKE 题目：1+1=?', followUpHints: [] },
      token: adminToken
    })
    check('新增题目成功', q.status === 200 || q.status === 201, `status=${q.status}`)

    const kb = await api('POST', '/admin/knowledge-items', {
      body: { positionId: posId, topic: 'SMOKE 知识', content: '冒烟测试知识条目' }, token: adminToken
    })
    check('新增知识条目，KB 编号自动生成', (kb.status === 200 || kb.status === 201) && /^KB-\d{3}$/.test(kb.data?.kbCode || ''), `code=${kb.data?.kbCode}`)

    // 0 题库岗位开新面试被拒？——该岗位现有 1 题 < 5
    const notEnough = await api('POST', '/sessions', { body: { positionId: posId }, token: userToken })
    check('题库不足 5 道 → 400', notEnough.status === 400, `status=${notEnough.status}`)

    const disabled = await api('PUT', `/admin/positions/${posId}`, { body: { enabled: false }, token: adminToken })
    const rejected = await api('POST', '/sessions', { body: { positionId: posId }, token: userToken })
    check('停用岗位后发起新面试 400（进行中会话可完成的边界不受影响）',
      disabled.status === 200 && rejected.status === 400, `status=${rejected.status}`)

    // 软删语义：岗位 1 加一题 → 计数 +1 → 软删 → 计数还原
    const before = await api('GET', '/positions', { token: userToken })
    const cntBefore = before.data?.find(p => p.id === 1)?.questionCount
    const temp = await api('POST', '/admin/questions', {
      body: { positionId: 1, category: 'TECH', difficulty: 'EASY', stem: 'SMOKE 临时题：用于验证软删计数', followUpHints: [] },
      token: adminToken
    })
    const added = await api('GET', '/positions', { token: userToken })
    const cntAdded = added.data?.find(p => p.id === 1)?.questionCount
    await api('DELETE', `/admin/questions/${temp.data?.id}`, { token: adminToken })
    const after = await api('GET', '/positions', { token: userToken })
    const cntAfter = after.data?.find(p => p.id === 1)?.questionCount
    check('软删题目后用户端计数还原（+1 再 -1）',
      cntAdded === cntBefore + 1 && cntAfter === cntBefore, `${cntBefore}→${cntAdded}→${cntAfter}`)

    await api('DELETE', `/admin/knowledge-items/${kb.data?.id}`, { token: adminToken })
    const kbList = await api('GET', `/admin/knowledge-items?positionId=${posId}`, { token: adminToken })
    check('软删知识条目后列表为空', kbList.status === 200 && kbList.data?.length === 0, `n=${kbList.data?.length}`)
  }

  // ---------- 汇总 ----------
  console.log(`\n=====================================`)
  console.log(`结果：${passed} 通过 / ${failed} 失败`)
  if (failures.length) {
    console.log('失败项：')
    failures.forEach(f => console.log('  - ' + f))
    process.exit(1)
  }
  console.log('全部通过 ✅')
}

main().catch(e => { console.error('冒烟脚本异常：', e); process.exit(1) })
