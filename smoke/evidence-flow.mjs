/**
 * 入口流程完整截图采集（评分材料第五步证据）
 * 运行：node smoke/evidence-flow.mjs   （需后端 8081 + 前端 5174 已启动，provider=deepseek）
 * 流程：API 注册+走一场真实面试（Q1 三轮 + Q2 一轮，提前结束）→
 *       UI 表单登录 → 截图历史/回放列表/回放详情/报告/成长曲线/错题本 → 管理员截管理端
 */
import { spawnSync } from 'node:child_process'
import { existsSync } from 'node:fs'
import { join } from 'node:path'

const API = 'http://127.0.0.1:8081/api/v1'
const UI = 'http://127.0.0.1:5174'
const ts = Date.now()
const EMAIL = `evidence-${ts}@test.local`
const PASS = 'password123'

function resolveCli() {
  const candidates = [
    join(process.env.APPDATA || '', 'npm/node_modules/@playwright/cli/playwright-cli.js'),
    'C:/Users/lenovo/AppData/Roaming/npm/node_modules/@playwright/cli/playwright-cli.js'
  ]
  for (const p of candidates) if (p && existsSync(p)) return p
  return null
}
const CLI = resolveCli()
const run = (args) => {
  const r = spawnSync(process.execPath, [CLI, ...args], { encoding: 'utf8', maxBuffer: 20 * 1024 * 1024 })
  return (r.stdout || '') + (r.stderr || '')
}

const api = async (method, path, { body, token } = {}) => {
  const res = await fetch(API + path, {
    method,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  let data = null
  try { data = await res.json() } catch { /* 204 */ }
  return { status: res.status, data }
}

const main = async () => {
  // ---------- 1. 注册 + 走一场真实面试 ----------
  const reg = await api('POST', '/auth/register', { body: { email: EMAIL, password: PASS, displayName: '截图采集' } })
  if (reg.status >= 300) throw new Error('register failed: ' + JSON.stringify(reg))
  const token = reg.data.token

  const s = await api('POST', '/sessions', { body: { positionId: 1 }, token })
  if (s.status !== 201) throw new Error('create failed: ' + s.status)
  const sessionId = s.data.id
  const items = s.data.questionItems
  let version = s.data.version
  console.log('[1] 会话', sessionId, '创建，题数', items.length)

  const answer = (itemId, content) =>
    api('POST', `/sessions/${sessionId}/answers`, {
      body: { questionItemId: itemId, content, answerToken: crypto.randomUUID(), clientVersion: version },
      token
    })

  const B_PLUS = 'B+树叶子节点用双向链表串联支持范围扫描，哈希不支持范围；InnoDB 磁盘 IO 模型下 B+树矮胖能减少树高和 IO 次数。'

  // Q1：主问 + 追问1 + 追问2（真实 DeepSeek 同步生成追问）
  let cur = items[0]
  for (let round = 1; round <= 3; round++) {
    const r = await answer(cur.id, B_PLUS)
    if (r.status !== 201 && r.status !== 200) throw new Error('answer failed: ' + r.status + ' ' + JSON.stringify(r.data))
    version = r.data.sessionVersion ?? version
    console.log(`    Q1 第${round}轮定稿，followUpState=${r.data.followUpState}`)
    if (r.data.nextQuestionItemId && r.data.nextQuestionItemId !== cur.id) { cur = items.find(q => q.id === r.data.nextQuestionItemId); break }
    if (r.data.followUpState !== 'READY') break
  }

  // Q2：答一轮主问（固定无关文本 → 真实评分大概率 ≤2 进错题本）
  const q2 = await answer(items[1].id, B_PLUS)
  if (q2.status >= 300) throw new Error('Q2 answer failed: ' + q2.status)
  version = q2.data.sessionVersion ?? version
  console.log('    Q2 主问定稿')

  const fin = await api('POST', `/sessions/${sessionId}/finish`, { token })
  console.log('[2] 提前结束:', fin.status, fin.data?.status)

  const rep = await api('POST', `/sessions/${sessionId}/report`, { token })
  if (rep.status !== 200) throw new Error('report failed: ' + rep.status)
  const scores = (rep.data.payload?.perQuestion || []).map(q => `题${q.questionIndex}=${q.score ?? 'null'}`).join(' ')
  console.log(`[3] 报告 COMPLETED，总分 ${rep.data.totalScore}，逐题 ${scores}`)

  // ---------- 2. UI 截图（表单登录，单命令完成） ----------
  const script = `async page => {
    const login = async (email, pass) => {
      await page.goto('${UI}/login')
      await page.locator('input[type=email]:visible').fill(email)
      await page.locator('input[type=password]:visible').fill(pass)
      await page.getByRole('button', { name: /登/ }).click()
      await page.waitForURL('**/positions', { timeout: 20000 })
    }
    await login('${EMAIL}', '${PASS}')

    await page.goto('${UI}/history')
    await page.waitForTimeout(1500)
    await page.screenshot({ path: '.playwright-ui/ev-1-history.png', fullPage: true })

    await page.goto('${UI}/review')
    await page.waitForTimeout(1500)
    await page.screenshot({ path: '.playwright-ui/ev-2-review-list.png', fullPage: true })

    await page.goto('${UI}/review/${sessionId}')
    await page.waitForTimeout(1800)
    await page.screenshot({ path: '.playwright-ui/ev-3-review-detail.png', fullPage: true })

    await page.goto('${UI}/report/${sessionId}')
    await page.waitForTimeout(2000)
    await page.screenshot({ path: '.playwright-ui/ev-4-report.png', fullPage: true })

    await page.goto('${UI}/growth')
    await page.waitForTimeout(1800)
    await page.screenshot({ path: '.playwright-ui/ev-5-growth.png', fullPage: true })

    await page.goto('${UI}/weakness')
    await page.waitForTimeout(1800)
    await page.screenshot({ path: '.playwright-ui/ev-6-weakness.png', fullPage: true })

    // 切管理员
    await page.evaluate(() => { localStorage.clear(); sessionStorage.clear() })
    await page.goto('${UI}/login')
    await page.locator('input[type=email]:visible').fill('admin@interview.local')
    await page.locator('input[type=password]:visible').fill('admin123')
    await page.getByRole('button', { name: /登/ }).click()
    await page.waitForURL('**/admin', { timeout: 20000 })
    await page.waitForTimeout(1500)
    await page.screenshot({ path: '.playwright-ui/ev-7-admin.png', fullPage: true })
    return 'EVIDENCE-OK session=${sessionId}'
  }`

  console.log('== UI 截图开始 ==')
  console.log(run(['open', `${UI}/login`]).includes('Page Title') ? '浏览器已打开' : '浏览器打开异常（继续尝试）')
  const out = run(['run-code', script])
  const ok = out.includes('EVIDENCE-OK')
  console.log(ok ? out.match(/EVIDENCE-OK.*/)?.[0] : out.split('\n').slice(-10).join('\n'))
  run(['close'])
  if (!ok) process.exit(1)
  console.log('全部截图完成 ✅')
}

main().catch(e => { console.error('EVIDENCE-FAIL:', e.message); process.exit(1) })
