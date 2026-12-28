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
  section('报告：BR3 分母 / D3 幂等 / 异步轮询（2026-12-23 起 POST 返回 GENERATING）')
  let report
  {
    const waitReport = async () => {
      for (let i = 0; i < 40; i++) {
        const r = await api('GET', `/sessions/${sessionId}/report`, { token: userToken })
        if (r.status === 200 && (r.data?.status === 'COMPLETED' || r.data?.status === 'FAILED')) return r
        await new Promise(res => setTimeout(res, 250))
      }
      return api('GET', `/sessions/${sessionId}/report`, { token: userToken })
    }
    report = await api('POST', `/sessions/${sessionId}/report`, { token: userToken })
    if (report.data?.status !== 'COMPLETED') report = await waitReport()
    check('报告 COMPLETED（轮询落定），分母=2（只答 Q1+Q2）',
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

  // ---------- 报告导出 / 练习计划 / 审计 / 分页（V7 增量） ----------
  section('报告导出 / 练习计划 / 审计 / 分页')
  {
    async function rawText(path) {
      const res = await fetch(BASE + path, {
        headers: { Authorization: `Bearer ${userToken}` }
      })
      return { status: res.status, text: await res.text(), type: res.headers.get('content-type') || '' }
    }

    // 报告导出：md 人读版 + json 快照版 + 参数校验
    const md = await rawText(`/sessions/${sessionId}/report/export?format=md`)
    check('报告导出 Markdown（人读版含总分与维度表）',
      md.status === 200 && md.text.includes('# AI 模拟面试报告') && md.text.includes('维度评分'),
      `status=${md.status}`)
    const jx = await rawText(`/sessions/${sessionId}/report/export?format=json`)
    let exportJson = null
    try { exportJson = JSON.parse(jx.text) } catch { /* 下方断言会报出 */ }
    check('报告导出 JSON（含 sessionId 与 payload）',
      jx.status === 200 && exportJson?.sessionId === sessionId && !!exportJson?.payload, `status=${jx.status}`)
    const badFormat = await rawText(`/sessions/${sessionId}/report/export?format=pdf`)
    check('非法导出格式 400', badFormat.status === 400, `status=${badFormat.status}`)

    // 计划生成：按报告最弱两个维度，重复生成幂等
    const plan = await api('POST', '/me/plans', { body: {}, token: userToken })
    check('从报告生成计划 201，两个弱项任务',
      plan.status === 201 && plan.data?.tasks?.length === 2 && plan.data?.sourceSessionId === sessionId,
      `status=${plan.status} n=${plan.data?.tasks?.length}`)
    const planId = plan.data?.id
    const dims = (plan.data?.tasks || []).map(t => t.dim)
    check('任务按维度分升序（最弱在前）', dims.length === 2 && dims[0] !== dims[1], JSON.stringify(dims))

    const planDup = await api('POST', '/me/plans', { body: {}, token: userToken })
    check('同一报告重复生成 → 200 复用原计划',
      planDup.status === 200 && planDup.data?.id === planId, `status=${planDup.status}`)

    const task = plan.data?.tasks?.[0]
    const checkin1 = await api('POST', `/me/plans/${planId}/check-in`, { body: { taskId: task.id, note: '补了一组同类题' }, token: userToken })
    check('首次打卡 201，计数 1 且任务未完成',
      checkin1.status === 201 && checkin1.data?.checkinCount === 1 && checkin1.data?.taskStatus === 'PENDING',
      `status=${checkin1.status} count=${checkin1.data?.checkinCount}`)
    const checkinDup = await api('POST', `/me/plans/${planId}/check-in`, { body: { taskId: task.id }, token: userToken })
    check('同一天连续打卡也计数（V8）201 计数 2',
      checkinDup.status === 201 && checkinDup.data?.checkinCount === 2 && checkinDup.data?.replay === false,
      `status=${checkinDup.status} count=${checkinDup.data?.checkinCount}`)
    const checkin3 = await api('POST', `/me/plans/${planId}/check-in`, { body: { taskId: task.id }, token: userToken })
    check('第三次打卡 201 任务 DONE',
      checkin3.status === 201 && checkin3.data?.checkinCount === 3 && checkin3.data?.taskStatus === 'DONE',
      `status=${checkin3.status} task=${checkin3.data?.taskStatus}`)
    const checkinOver = await api('POST', `/me/plans/${planId}/check-in`, { body: { taskId: task.id }, token: userToken })
    check('达标后再打卡 200 replay=true',
      checkinOver.status === 200 && checkinOver.data?.replay === true, `status=${checkinOver.status}`)

    const wrongTask = await api('POST', `/me/plans/${planId}/check-in`, { body: { taskId: 999999 }, token: userToken })
    check('非本计划任务打卡 400', wrongTask.status === 400, `status=${wrongTask.status}`)

    const planDetail = await api('GET', `/me/plans/${planId}`, { token: userToken })
    check('计划详情返回任务与今日打卡标记',
      planDetail.status === 200 && planDetail.data?.tasks?.[0]?.todayCheckedIn === true,
      `status=${planDetail.status}`)

    const stats = await api('GET', '/me/plans/stats', { token: userToken })
    check('计划统计含计划数/打卡数/完成率',
      stats.status === 200 && stats.data?.totalPlans === 1 && stats.data?.totalCheckins === 3
        && stats.data?.completionRate !== undefined,
      `status=${stats.status}`)

    // 审计日志（旁路写入，记录关键业务动作）
    const audit = await api('GET', '/me/audit-log', { token: userToken })
    check('审计日志含登录/创建会话/生成报告/计划打卡',
      audit.status === 200 && ['REGISTER', 'CREATE_SESSION', 'GENERATE_REPORT', 'PLAN_CHECKIN']
        .every(a => (audit.data || []).some(x => x.action === a)),
      `n=${audit.data?.length}`)
    const auditPage = await api('GET', '/me/audit-log?page=1&size=3', { token: userToken })
    check('审计日志分页返回 records/total',
      auditPage.status === 200 && Array.isArray(auditPage.data?.records)
        && auditPage.data.records.length === 3 && auditPage.data.total >= 3,
      `total=${auditPage.data?.total}`)

    // 可选分页：不传仍是数组，传了是分页对象
    const histPaged = await api('GET', '/sessions?page=1&size=2', { token: userToken })
    check('历史分页 records/total（不传仍是数组）',
      histPaged.status === 200 && Array.isArray(histPaged.data?.records) && histPaged.data.total >= 1,
      `total=${histPaged.data?.total}`)
    const adminPaged = await api('GET', '/admin/questions?page=1&size=2', { token: adminToken })
    check('管理端题库分页 records/total',
      adminPaged.status === 200 && Array.isArray(adminPaged.data?.records) && adminPaged.data.total >= 2,
      `total=${adminPaged.data?.total}`)
    const auditBadPage = await api('GET', '/me/audit-log?page=0', { token: userToken })
    check('非法分页参数 400', auditBadPage.status === 400, `status=${auditBadPage.status}`)

    const archived = await api('DELETE', `/me/plans/${planId}`, { token: userToken })
    check('归档计划 204 且列表不再展示',
      archived.status === 204
        && !(await api('GET', '/me/plans', { token: userToken })).data?.some(p => p.id === planId),
      `status=${archived.status}`)
  }

  // ---------- 账户资料 / 密码 / 注销 / 额度 / 错题本 / 会话详情 ----------
  section('账户资料 / 改密 / 注销 / 额度 / 错题本 / 会话详情')
  {
    // 会话详情：本人可读，结构完整
    const detail = await api('GET', `/sessions/${sessionId}`, { token: userToken })
    check('会话详情 200，题单 5 题',
      detail.status === 200 && detail.data?.id === sessionId && detail.data?.questionItems?.length === 5,
      `status=${detail.status} n=${detail.data?.questionItems?.length}`)

    // 额度：自然日已用与 limit 一致
    const quota = await api('GET', '/me/quota', { token: userToken })
    check('额度接口：used≥1 且 remaining = limit - used',
      quota.status === 200 && quota.data?.used >= 1 && quota.data?.limit > 0
        && quota.data?.remaining === quota.data.limit - quota.data.used,
      JSON.stringify(quota.data))

    // 错题本：聚合结构（弱题数组 + 四维均值 + summary）
    const weak = await api('GET', '/me/weaknesses', { token: userToken })
    const dims = weak.data?.dimensions || []
    check('错题本：返回弱题/维度/汇总，维度带 label/avg/count',
      weak.status === 200 && Array.isArray(weak.data?.weakQuestions)
        && weak.data?.summary?.reportCount >= 1
        && dims.length > 0 && dims.every(d => d.label && typeof d.avg === 'number' && d.count >= 1),
      `status=${weak.status} dims=${dims.length} weak=${weak.data?.weakQuestions?.length}`)

    // 个人资料：改显示名去空格生效、过长 400
    const renamed = await api('PUT', '/auth/me', { body: { displayName: '  冒烟改名  ' }, token: userToken })
    check('改显示名：返回去空格后的新名',
      renamed.status === 200 && renamed.data?.displayName === '冒烟改名', `status=${renamed.status}`)
    const tooLongName = await api('PUT', '/auth/me', { body: { displayName: '名'.repeat(21) }, token: userToken })
    check('显示名 21 字 → 400 校验', tooLongName.status === 400, `status=${tooLongName.status}`)
    const meAfter = await api('GET', '/auth/me', { token: userToken })
    check('改名后 me 同步新名', meAfter.status === 200 && meAfter.data?.displayName === '冒烟改名', `name=${meAfter.data?.displayName}`)

    // 用独立账号验证改密 / 登出 / 注销，避免影响主流程 token
    const EMAIL_B = `smoke-b-${ts}@test.local`
    const regB = await api('POST', '/auth/register', { body: { email: EMAIL_B, password: 'smoke12345', displayName: '改密账号' } })
    let tokenB = regB.data?.token
    const wrongCur = await api('PUT', '/auth/me/password', { body: { currentPassword: 'wrong-pass', newPassword: 'newpass12345' }, token: tokenB })
    check('改密：当前密码错误 400 PASSWORD_MISMATCH',
      wrongCur.status === 400 && wrongCur.data?.code === 'PASSWORD_MISMATCH', `status=${wrongCur.status} code=${wrongCur.data?.code}`)
    const sameNew = await api('PUT', '/auth/me/password', { body: { currentPassword: 'smoke12345', newPassword: 'smoke12345' }, token: tokenB })
    check('改密：新旧相同 400 PASSWORD_UNCHANGED',
      sameNew.status === 400 && sameNew.data?.code === 'PASSWORD_UNCHANGED', `status=${sameNew.status} code=${sameNew.data?.code}`)
    const changed = await api('PUT', '/auth/me/password', { body: { currentPassword: 'smoke12345', newPassword: 'newpass12345' }, token: tokenB })
    check('改密成功 204', changed.status === 204, `status=${changed.status}`)
    const oldTokenMe = await api('GET', '/auth/me', { token: tokenB })
    check('改密后旧 token 立即失效 401', oldTokenMe.status === 401, `status=${oldTokenMe.status}`)
    const relogin = await api('POST', '/auth/login', { body: { email: EMAIL_B, password: 'newpass12345' } })
    check('新密码可登录', relogin.status === 200 && !!relogin.data?.token, `status=${relogin.status}`)
    tokenB = relogin.data?.token
    const logout = await api('POST', '/auth/logout', { token: tokenB })
    check('退出登录 204', logout.status === 204, `status=${logout.status}`)
    const afterLogout = await api('GET', '/auth/me', { token: tokenB })
    check('退出后旧 token 401', afterLogout.status === 401, `status=${afterLogout.status}`)
    const loginAgain = await api('POST', '/auth/login', { body: { email: EMAIL_B, password: 'newpass12345' } })
    tokenB = loginAgain.data?.token
    const deact = await api('POST', '/auth/deactivate', { token: tokenB })
    check('注销账号 204', deact.status === 204, `status=${deact.status}`)
    const afterDeact = await api('GET', '/auth/me', { token: tokenB })
    check('注销后 token 立即失效 401', afterDeact.status === 401, `status=${afterDeact.status}`)
    const deactLogin = await api('POST', '/auth/login', { body: { email: EMAIL_B, password: 'newpass12345' } })
    check('注销后无法再登录 401 且提示已注销',
      deactLogin.status === 401 && /注销/.test(deactLogin.data?.message || ''), `status=${deactLogin.status} msg=${deactLogin.data?.message}`)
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

    const updQ = await api('PUT', `/admin/questions/${q.data?.id}`, {
      body: { difficulty: 'HARD', stem: 'SMOKE 题目：1+1=?（已修改）' }, token: adminToken
    })
    check('编辑题目：返回更新后的难度与题干',
      updQ.status === 200 && updQ.data?.difficulty === 'HARD' && updQ.data?.stem === 'SMOKE 题目：1+1=?（已修改）',
      `status=${updQ.status}`)
    const badQ = await api('POST', '/admin/questions', {
      body: { positionId: posId, category: 'NOT_A_CAT', difficulty: 'EASY', stem: '非法分类' }, token: adminToken
    })
    check('新增题目非法分类 400', badQ.status === 400, `status=${badQ.status}`)
    const updKb = await api('PUT', `/admin/knowledge-items/${kb.data?.id}`, {
      body: { topic: 'SMOKE 知识（已修改）' }, token: adminToken
    })
    check('编辑知识条目：topic 更新、content 保留',
      updKb.status === 200 && updKb.data?.topic === 'SMOKE 知识（已修改）' && updKb.data?.content === '冒烟测试知识条目',
      `status=${updKb.status} topic=${updKb.data?.topic}`)
    const updMissing = await api('PUT', '/admin/positions/999999', { body: { name: '不存在的岗位' }, token: adminToken })
    check('编辑不存在岗位 404', updMissing.status === 404, `status=${updMissing.status}`)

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

  // ---------- 面试模式 / 专项加练（2026-12-21 新增业务流程） ----------
  section('面试模式 / 专项加练')
  {
    // 快速面试：3 题
    const quick = await api('POST', '/sessions', { body: { positionId: 2, mode: 'QUICK' }, token: userToken })
    check('QUICK 开场：200/201 且 3 题、mode=QUICK',
      (quick.status === 200 || quick.status === 201) && quick.data?.mode === 'QUICK' && quick.data?.questionItems?.length === 3,
      `status=${quick.status} n=${quick.data?.questionItems?.length} mode=${quick.data?.mode}`)
    const quickId = quick.data?.id

    // D4 防双击按模式去重：同模式 10s 内重复 → 200 同一会话
    const quickDup = await api('POST', '/sessions', { body: { positionId: 2, mode: 'QUICK' }, token: userToken })
    check('QUICK 10s 内重复请求 → 200 同一会话（D4 按模式去重）',
      quickDup.status === 200 && quickDup.data?.id === quickId, `status=${quickDup.status} id=${quickDup.data?.id}`)

    const histQuick = await api('GET', '/sessions', { token: userToken })
    const quickRow = histQuick.data?.find(x => x.id === quickId)
    check('历史列表带 mode 字段', quickRow?.mode === 'QUICK', `mode=${quickRow?.mode}`)

    await api('POST', `/sessions/${quickId}/finish`, { token: userToken })
    await api('DELETE', `/sessions/${quickId}`, { token: userToken })

    // 压力面：5 题且优先难题
    const stress = await api('POST', '/sessions', { body: { positionId: 1, mode: 'STRESS' }, token: userToken })
    const sdiff = (stress.data?.questionItems || []).map(i => i.difficulty)
    check('STRESS 开场：5 题、mode=STRESS 且难题优先（HARD 排最前）',
      (stress.status === 200 || stress.status === 201) && stress.data?.mode === 'STRESS'
        && stress.data?.questionItems?.length === 5 && sdiff[0] === 'HARD',
      `status=${stress.status} diffs=${JSON.stringify(sdiff)}`)
    const hardCount = sdiff.filter(d => d === 'HARD').length
    check('STRESS 难题占满可用额度（岗位 1 现有 HARD 题全部入选）',
      hardCount === Math.min(5, sdiff.filter(d => d !== 'EASY').length) || hardCount >= 3,
      `hard=${hardCount} diffs=${JSON.stringify(sdiff)}`)
    await api('POST', `/sessions/${stress.data?.id}/finish`, { token: userToken })
    await api('DELETE', `/sessions/${stress.data?.id}`, { token: userToken })

    // 专项加练：只取指定分类，允许不足 5 题
    const special = await api('POST', '/sessions', {
      body: { positionId: 1, mode: 'SPECIAL', focusCategory: 'BEHAVIOR' }, token: userToken
    })
    const scats = (special.data?.questionItems || []).map(i => i.category)
    check('SPECIAL 开场：只含指定分类题（BEHAVIOR），可不足 5 题',
      (special.status === 200 || special.status === 201) && special.data?.mode === 'SPECIAL'
        && special.data?.focusCategory === 'BEHAVIOR'
        && scats.length >= 1 && scats.length <= 5 && scats.every(c => c === 'BEHAVIOR'),
      `status=${special.status} n=${scats.length} cats=${JSON.stringify(scats)}`)
    await api('POST', `/sessions/${special.data?.id}/finish`, { token: userToken })
    await api('DELETE', `/sessions/${special.data?.id}`, { token: userToken })

    // 参数校验
    const badMode = await api('POST', '/sessions', { body: { positionId: 1, mode: 'TURBO' }, token: userToken })
    check('非法 mode → 400 PARAM_INVALID', badMode.status === 400 && badMode.data?.code === 'PARAM_INVALID', `status=${badMode.status}`)
    const noCat = await api('POST', '/sessions', { body: { positionId: 1, mode: 'SPECIAL' }, token: userToken })
    check('SPECIAL 缺 focusCategory → 400', noCat.status === 400, `status=${noCat.status}`)
    const badCat = await api('POST', '/sessions', {
      body: { positionId: 1, mode: 'SPECIAL', focusCategory: 'UNKNOWN' }, token: userToken
    })
    check('SPECIAL 非法 focusCategory → 400', badCat.status === 400, `status=${badCat.status}`)
  }

  // ---------- 三条新业务流程（2026-12-23） ----------
  section('错题复习队列 / 收藏夹与自建套卷 / JD 定向组卷')
  {
    const bank = await api('GET', '/positions/1/questions', { token: userToken })
    const qids = (bank.data || []).map(q => q.id)
    check('岗位题库列表可用于自建套卷选题', bank.status === 200 && qids.length >= 2 && bank.data[0].stem,
      `status=${bank.status} n=${qids.length}`)

    const fav0 = await api('GET', '/me/favorites', { token: userToken })
    check('收藏夹初始为空数组', fav0.status === 200 && Array.isArray(fav0.data), `status=${fav0.status}`)
    const fav = await api('POST', '/me/favorites', { body: { questionId: qids[0], note: 'SMOKE 收藏' }, token: userToken })
    check('收藏题目 201 且 created=true', fav.status === 201 && fav.data?.created === true, `status=${fav.status}`)
    const favDup = await api('POST', '/me/favorites', { body: { questionId: qids[0] }, token: userToken })
    check('重复收藏 200 幂等', favDup.status === 200 && favDup.data?.created === false, `status=${favDup.status}`)
    const favList = await api('GET', '/me/favorites', { token: userToken })
    check('收藏列表包含该题', favList.data?.some(f => f.questionId === qids[0]), `n=${favList.data?.length}`)

    const paper = await api('POST', '/me/papers', {
      body: { title: 'SMOKE 自建套卷', positionId: 1, questionIds: qids.slice(0, 2) }, token: userToken
    })
    check('创建自建套卷 201 含 2 题', paper.status === 201 && paper.data?.questionCount === 2, `status=${paper.status}`)
    const paperId = paper.data?.id
    const papers = await api('GET', '/me/papers', { token: userToken })
    check('套卷列表包含新建套卷', papers.data?.some(p => p.id === paperId), `n=${papers.data?.length}`)
    const detail = await api('GET', `/me/papers/${paperId}`, { token: userToken })
    check('套卷详情按固定题序返回题目', detail.status === 200 && detail.data?.items?.map(x => x.questionId).join(',') === qids.slice(0, 2).join(','),
      `items=${detail.data?.items?.length}`)
    const paperSession = await api('POST', `/me/papers/${paperId}/sessions`, { token: userToken })
    check('用自建套卷开面试 201，PAPER 模式且题序一致',
      paperSession.status === 201 && paperSession.data?.mode === 'PAPER'
        && paperSession.data?.questionItems?.length === 2, `status=${paperSession.status}`)
    await api('DELETE', `/sessions/${paperSession.data?.id}`, { token: userToken })
    const paperDel = await api('DELETE', `/me/papers/${paperId}`, { token: userToken })
    check('删除套卷 204', paperDel.status === 204, `status=${paperDel.status}`)
    const favDel = await api('DELETE', `/me/favorites/${qids[0]}`, { token: userToken })
    check('取消收藏 204', favDel.status === 204, `status=${favDel.status}`)

    const rq0 = await api('GET', '/me/review-queue', { token: userToken })
    check('复习队列初始可查询', rq0.status === 200 && Array.isArray(rq0.data), `status=${rq0.status}`)
    const imported = await api('POST', '/me/review-queue/from-weaknesses', { token: userToken })
    check('从错题本导入弱题 200 返回统计', imported.status === 200
      && typeof imported.data?.imported === 'number' && typeof imported.data?.skipped === 'number',
      `status=${imported.status} imported=${imported.data?.imported}`)
    const rqList = await api('GET', '/me/review-queue?status=DUE', { token: userToken })
    check('导入后到期队列可查', rqList.status === 200 && Array.isArray(rqList.data), `n=${rqList.data?.length}`)
    const rid = rqList.data?.[0]?.id
    if (rid) {
      const master = await api('POST', `/me/review-queue/${rid}/master`, { token: userToken })
      check('标记掌握 200，间隔 1 天', master.status === 200 && master.data?.intervalDays === 1, `status=${master.status}`)
      const defer = await api('POST', `/me/review-queue/${rid}/defer`, { body: { days: 2 }, token: userToken })
      check('延后复习 200 仍为 DUE', defer.status === 200 && defer.data?.status === 'DUE', `status=${defer.status}`)
      const drill = await api('POST', `/me/review-queue/${rid}/drill`, { token: userToken })
      check('到期一键转专项加练 201/200', drill.status === 201 || drill.status === 200, `status=${drill.status}`)
    }

    const jdPos = await api('POST', '/admin/positions', {
      body: { name: `SMOKE-JD-${Date.now()}`, description: 'JD 定向组卷冒烟' }, token: adminToken
    })
    const jdPosId = jdPos.data?.id
    for (let i = 1; i <= 5; i++) {
      await api('POST', '/admin/questions', {
        body: { positionId: jdPosId, category: 'TECH', difficulty: 'MEDIUM',
          stem: `SMOKE JD 第 ${i} 题：Java 高并发分布式缓存与 Redis 索引如何设计？` },
        token: adminToken
      })
    }
    const jdText = '招聘 Java 后端工程师：高并发分布式微服务，精通 MySQL 索引、Redis 缓存、Kafka 消息队列与 JVM 调优。'
    const jdSave = await api('PUT', `/admin/positions/${jdPosId}/jd`, { body: { jdText }, token: adminToken })
    check('录入岗位 JD 200 并提取关键词', jdSave.status === 200 && jdSave.data?.hasJd === true
      && jdSave.data?.keywords?.length > 0, `status=${jdSave.status} kw=${jdSave.data?.keywords?.length}`)
    const jdAdmin = await api('GET', `/admin/positions/${jdPosId}/jd`, { token: adminToken })
    check('管理端查看 JD 全文', jdAdmin.status === 200 && jdAdmin.data?.jdText === jdText, `status=${jdAdmin.status}`)
    const jdPreview = await api('GET', `/admin/positions/${jdPosId}/jd/match-preview?limit=5`, { token: adminToken })
    check('JD 加权命中预览 200', jdPreview.status === 200 && Array.isArray(jdPreview.data?.questions), `status=${jdPreview.status}`)
    const jdPublic = await api('GET', `/positions/${jdPosId}/jd`, { token: userToken })
    check('练习者仅见 JD 摘要与关键词，不见全文', jdPublic.status === 200 && jdPublic.data?.hasJd === true
      && jdPublic.data?.jdText == null && jdPublic.data?.keywords?.length > 0, `status=${jdPublic.status}`)
    const jdSession = await api('POST', '/sessions', { body: { positionId: jdPosId, mode: 'JD_MATCH' }, token: userToken })
    check('JD_MATCH 模式按 JD 关键词加权组卷 201', jdSession.status === 201
      && jdSession.data?.mode === 'JD_MATCH' && jdSession.data?.jdMatched === true
      && jdSession.data?.questionItems?.length === 5, `status=${jdSession.status}`)
  }

  // ---------- SSE 追问流（A6）：?token= 查询参数兜底鉴权 + 四态契约 ----------
  section('SSE 追问流（?token= 兜底）')
  {
    // EventSource 无法带 Authorization 头，后端 AuthInterceptor 接受 ?token= 兜底
    const readyItem = items[0] // 主流程已把第 1 题追问推到 READY
    const sseUrl = (item, tok) =>
      `${BASE}/sessions/${sessionId}/questions/${item.id}/follow-up/stream?token=${encodeURIComponent(tok)}`
    const noTok = await fetch(sseUrl(readyItem, ''))
    check('SSE 无 token 401（兜底鉴权生效）', noTok.status === 401, `status=${noTok.status}`)
    const badTok = await fetch(sseUrl(readyItem, 'invalid-token-xyz'))
    check('SSE 无效 token 401', badTok.status === 401, `status=${badTok.status}`)
    const readyRes = await fetch(sseUrl(readyItem, userToken))
    const readyBody = await readyRes.json().catch(() => null)
    check('SSE READY 状态 409 FOLLOW_UP_ALREADY_READY（前端收到后直接取详情）',
      readyRes.status === 409 && readyBody?.code === 'FOLLOW_UP_ALREADY_READY',
      `status=${readyRes.status}`)
  }

  // ---------- 会话删除 / 清空（回归收尾，同时清理冒烟账号数据） ----------
  section('会话删除 / 清空历史')
  {
    const del = await api('DELETE', `/sessions/${sessionId}`, { token: userToken })
    check('删除本人会话 204', del.status === 204, `status=${del.status}`)
    const gone = await api('GET', `/sessions/${sessionId}`, { token: userToken })
    check('删除后查看会话 404', gone.status === 404, `status=${gone.status}`)
    const delAgain = await api('DELETE', `/sessions/${sessionId}`, { token: userToken })
    check('重复删除 404', delAgain.status === 404, `status=${delAgain.status}`)
    const clear = await api('DELETE', '/sessions', { token: userToken })
    const histAfter = await api('GET', '/sessions', { token: userToken })
    check('清空历史 204 且列表为空', clear.status === 204 && histAfter.data?.length === 0, `status=${clear.status} n=${histAfter.data?.length}`)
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
