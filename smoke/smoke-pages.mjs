/**
 * AI 模拟面试平台 — 页面布局与全站导航回归
 * 运行：node smoke/smoke-pages.mjs （需后端 8081 + 前端 5174 已启动）
 * 覆盖：
 *  1) API 造一份「已完成 + 报告」数据（保证成长/回放/错题本页有内容）
 *  2) 登录后逐页访问：岗位 / 历史 / 回放 / 成长 / 错题本 / 个人资料
 *     - 四个页面已删除右栏（无 aside.rail），主内容铺满整宽（main-col = 页面内容宽）
 *     - 成长页表格铺满卡片，操作列固定在最右（按钮贴近表格右缘）
 *     - 全站无横向溢出、无控制台报错
 *  3) 管理端登录 → /admin 三 Tab 正常
 *  4) 390 移动端视口：登录页与四个页面不横向溢出
 *  5) 登录页 1440：左屏主视觉与溶解遮罩在位
 */
import { spawnSync } from 'node:child_process'
import { existsSync } from 'node:fs'
import { join } from 'node:path'

const UI = process.env.UI_BASE || 'http://127.0.0.1:5174'
const API = process.env.API_BASE || 'http://127.0.0.1:8081/api/v1'
const ts = Date.now()
const EMAIL = `pages-${ts}@test.local`
const PWD = 'smoke12345'

async function api(method, path, { body, token } = {}) {
  const res = await fetch(API + path, {
    method,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  let data = null
  try { data = await res.json() } catch { /* 204 */ }
  if (!res.ok) throw new Error(`${method} ${path} -> ${res.status} ${JSON.stringify(data)}`)
  return data
}

/** 用 API 造一条已完成会话（Q1 主问+2 追问 → 结束 → 报告），保证页面有数据 */
async function seedDoneSession() {
  const reg = await api('POST', '/auth/register', { body: { email: EMAIL, password: PWD, displayName: '页面巡检' } })
  const token = reg.token
  const s = await api('POST', '/sessions', { body: { positionId: 1 }, token })
  const item = s.questionItems[0]
  let version = s.version, answerToken
  for (let round = 0; round < 3; round++) {
    answerToken = crypto.randomUUID()
    const r = await api('POST', `/sessions/${s.id}/answers`, {
      body: { questionItemId: item.id, content: `页面巡检第 ${round + 1} 轮：B+ 树叶子节点是双向链表，范围扫描顺序读盘。`, answerToken, clientVersion: version },
      token
    })
    version = r.sessionVersion
  }
  await api('POST', `/sessions/${s.id}/finish`, { token })
  await api('POST', `/sessions/${s.id}/report`, { token })
  // 报告已异步化：轮询直到 COMPLETED（FakeLLM 秒级），后续页面才有数据可读
  for (let i = 0; i < 40; i++) {
    const rep = await api('GET', `/sessions/${s.id}/report`, { token })
    if (rep?.status === 'COMPLETED') break
    await new Promise(res => setTimeout(res, 250))
  }
  // 另开一场「专项加练」进行中会话：历史列表会展示模式标签
  const sp = await api('POST', '/sessions', { body: { positionId: 1, mode: 'SPECIAL', focusCategory: 'BEHAVIOR' }, token })
  return { token, sessionId: s.id, specialId: sp.id, specialItems: sp.questionItems?.length }
}

function resolveCli() {
  const candidates = [
    join(process.env.APPDATA || '', 'npm/node_modules/@playwright/cli/playwright-cli.js'),
    'C:/Users/lenovo/AppData/Roaming/npm/node_modules/@playwright/cli/playwright-cli.js'
  ]
  for (const p of candidates) if (p && existsSync(p)) return p
  return null
}
const CLI = resolveCli()
function run(args) {
  if (CLI) {
    const r = spawnSync(process.execPath, [CLI, '-s=pages', ...args], { encoding: 'utf8', maxBuffer: 20 * 1024 * 1024 })
    return (r.stdout || '') + (r.stderr || '')
  }
  const r = spawnSync('playwright-cli', ['-s=pages', ...args], { shell: true, encoding: 'utf8', maxBuffer: 20 * 1024 * 1024 })
  return (r.stdout || '') + (r.stderr || '')
}

console.log('== 页面布局与导航巡检开始 ==')
const seed = await seedDoneSession()
console.log(`已造数据：会话 ${seed.sessionId}（COMPLETED + 报告）+ 专项加练会话 ${seed.specialId}（${seed.specialItems} 题）`)

const script = `async page => {
  const UI = ${JSON.stringify(UI)}
  const EMAIL = ${JSON.stringify(EMAIL)}
  const PWD = ${JSON.stringify(PWD)}
  const sessionId = ${seed.sessionId}
  const results = []
  const ok = (name, cond, extra) => { results.push({ name, pass: !!cond, extra: extra || '' }) }
  const errors = []
  page.on('pageerror', e => errors.push('pageerror: ' + e.message))
  page.on('console', m => { if (m.type() === 'error') errors.push('console: ' + m.text()) })

  // ---- 未登录先看登录页 1440 ----
  await page.setViewportSize({ width: 1440, height: 900 })
  await page.goto(UI + '/login', { waitUntil: 'networkidle' })
  await page.waitForTimeout(1200)
  const loginInfo = await page.evaluate(() => {
    const art = document.querySelector('.hero-art')
    const cs = art ? getComputedStyle(art) : null
    const r = art ? art.getBoundingClientRect() : null
    return {
      heroW: r ? Math.round(r.width) : 0,
      mask: cs ? (cs.maskImage || cs.webkitMaskImage || '') : ''
    }
  })
  ok('登录页左屏主视觉在位且 40% 宽', loginInfo.heroW > 300 && loginInfo.heroW < 700, JSON.stringify(loginInfo.heroW))
  ok('登录页主视觉遮罩生效（to right 溶解）', /linear-gradient/.test(loginInfo.mask) && /94%|0\.04/.test(loginInfo.mask), loginInfo.mask.slice(0, 80))
  ok('登录页无横向溢出', await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1))
  await page.screenshot({ path: '.playwright-ui/pages-login-1440.png' })

  // ---- 登录（UI） ----
  await page.locator('.form-box input').first().fill(EMAIL)
  await page.locator('.form-box input[type=password]').first().fill(PWD)
  await page.getByRole('button', { name: /登\\s*录/ }).click()
  await page.waitForURL('**/positions', { timeout: 20000 })

  const checkPage = async (path, opts) => {
    await page.goto(UI + path, { waitUntil: 'networkidle' })
    await page.waitForTimeout(1300)
    const info = await page.evaluate(() => {
      const pageEl = document.querySelector('.page')
      const main = document.querySelector('.main-col')
      const cs = pageEl ? getComputedStyle(pageEl) : null
      const pr = pageEl ? pageEl.getBoundingClientRect() : null
      const mr = main ? main.getBoundingClientRect() : null
      const contentW = pr && cs ? pr.width - parseFloat(cs.paddingLeft) - parseFloat(cs.paddingRight) : 0
      const table = document.querySelector('.point-table')
      const tr = table ? table.getBoundingClientRect() : null
      const ths = table ? [...table.querySelectorAll('.el-table__header th')] : []
      const lastTh = ths.length ? ths[ths.length - 1].getBoundingClientRect() : null
      const btns = table ? [...table.querySelectorAll('.el-table__body .el-button')] : []
      const lastBtn = btns.length ? btns[btns.length - 1].getBoundingClientRect() : null
      const firstCard = document.querySelector('.main-col .el-card')?.getBoundingClientRect() || null
      return {
        hasRail: !!document.querySelector('aside.rail'),
        hasRailCard: !!document.querySelector('.rail-card'),
        mainW: mr ? Math.round(mr.width) : 0,
        contentW: Math.round(contentW),
        overflow: document.documentElement.scrollWidth - window.innerWidth,
        tableW: tr ? Math.round(tr.width) : null,
        tableParentW: table ? (() => { const pe = table.parentElement; const pcs = getComputedStyle(pe); return Math.round(pe.clientWidth - parseFloat(pcs.paddingLeft) - parseFloat(pcs.paddingRight)) })() : null,
        histW: document.querySelector('.history-table') ? Math.round(document.querySelector('.history-table').getBoundingClientRect().width) : null,
        histParentW: document.querySelector('.history-table') ? (() => { const pe = document.querySelector('.history-table').parentElement; const pcs = getComputedStyle(pe); return Math.round(pe.clientWidth - parseFloat(pcs.paddingLeft) - parseFloat(pcs.paddingRight)) })() : null,
        lastThRightGap: lastTh && tr ? Math.round(tr.right - lastTh.right) : null,
        lastBtnRightGap: lastBtn && tr ? Math.round(tr.right - lastBtn.right) : null,
        headerLabels: ths.map(t => t.innerText.trim()),
        modeTags: [...document.querySelectorAll('.mode-tag')].map(e => e.innerText.trim()),
        cardW: firstCard ? Math.round(firstCard.width) : null,
      }
    })
    ok(path + ' 无右栏', !info.hasRail && !info.hasRailCard, JSON.stringify({ rail: info.hasRail }))
    ok(path + ' 主内容铺满整宽', Math.abs(info.mainW - info.contentW) <= 2, info.mainW + ' vs ' + info.contentW)
    ok(path + ' 无横向溢出', info.overflow <= 1, 'overflow=' + info.overflow)
    if (opts && opts.table) {
      ok(path + ' 表格铺满卡片', info.tableW >= info.tableParentW - 2 && info.tableW > 800, info.tableW + '/' + info.tableParentW)
      ok(path + ' 表头四列且操作在末尾', info.headerLabels.length === 4 && info.headerLabels[3] === '操作', JSON.stringify(info.headerLabels))
      ok(path + ' 操作列贴表格右缘（表头）', info.lastThRightGap != null && info.lastThRightGap <= 24, 'gap=' + info.lastThRightGap)
      ok(path + ' 操作按钮贴表格右缘（按钮）', info.lastBtnRightGap != null && info.lastBtnRightGap <= 40, 'gap=' + info.lastBtnRightGap)
    }
    if (opts && opts.cardFull) {
      ok(path + ' 主卡片铺满内容宽', info.cardW >= info.contentW - 24, info.cardW + '/' + info.contentW)
    }
    if (opts && opts.histTable) {
      ok(path + ' 历史表格铺满内容宽', info.histW >= info.histParentW - 2 && info.histW >= info.contentW - 40, info.histW + '/' + info.histParentW)
    }
    if (opts && opts.modeTag) {
      ok(path + ' 历史行展示专项加练模式标签', info.modeTags.some(t => t.includes('专项加练')), JSON.stringify(info.modeTags))
    }
    await page.screenshot({ path: '.playwright-ui/pages' + path.replace(/\\//g, '-') + '.png', fullPage: true })
  }

  await checkPage('/history', { histTable: true, modeTag: true })
  await checkPage('/review', { cardFull: false })
  await checkPage('/growth', { table: true, cardFull: true })
  await checkPage('/weakness', { cardFull: true })

  // ---- V7：报告导出按钮 / 练习计划页 ----
  await page.goto(UI + '/report/' + sessionId, { waitUntil: 'networkidle' })
  await page.waitForTimeout(800)
  const exportBtns = await page.getByRole('button', { name: /导出 (Markdown|JSON)/ }).count()
  ok('报告页提供 Markdown/JSON 导出按钮', exportBtns === 2, 'count=' + exportBtns)
  ok('报告页提供生成练习计划入口', await page.getByRole('button', { name: '生成练习计划' }).isVisible())

  ok('侧栏包含练习计划入口', await page.getByRole('link', { name: '练习计划' }).count() === 1)
  await checkPage('/plans', { cardFull: true })
  await page.getByRole('button', { name: '从最近报告生成' }).click()
  await page.locator('.task').first().waitFor({ timeout: 10000 })
  ok('计划页生成两个弱项任务', await page.locator('.task').count() === 2, 'n=' + await page.locator('.task').count())
  ok('计划页展示统计卡', (await page.locator('.stat').count()) >= 5)
  await page.locator('.task').first().getByRole('button', { name: '打卡' }).click()
  await page.waitForTimeout(900)
  const taskText = await page.locator('.task').first().innerText()
  ok('打卡后计数前进且按钮仍可继续打（V8 同日可连打）',
    taskText.includes('1/3 次') && !taskText.includes('已完成'), taskText.replace(/\s+/g, ' ').slice(0, 60))
  await page.screenshot({ path: '.playwright-ui/pages-plans.png', fullPage: true })

  await page.goto(UI + '/review/' + sessionId, { waitUntil: 'networkidle' })
  await page.waitForTimeout(900)
  ok('/review/{id} 回放页可打开', await page.evaluate(() => !/404|NotFound/.test(document.body.innerText)), page.url())
  await page.goto(UI + '/profile', { waitUntil: 'networkidle' })
  await page.waitForTimeout(800)
  ok('/profile 个人资料页可打开', await page.evaluate((em) => document.body.innerText.includes(em) || document.body.innerText.includes('个人'), EMAIL), '')
  await page.goto(UI + '/positions', { waitUntil: 'networkidle' })
  await page.waitForTimeout(800)
  ok('/positions 岗位页可打开', await page.getByRole('button', { name: '开始模拟面试' }).first().isVisible())
  // 开场前选模式弹层：标准 / 快速 / 压力面 / JD 定向组卷，可取消不建场次
  await page.getByRole('button', { name: '开始模拟面试' }).first().click()
  await page.waitForTimeout(500)
  const modeOpts = await page.locator('.mode-dialog .mode-item').allInnerTexts()
  ok('开场模式弹层提供标准/快速/压力面/JD 定向四选', modeOpts.length === 4 && modeOpts.join('|').includes('标准面试')
    && modeOpts.join('|').includes('快速面试') && modeOpts.join('|').includes('压力面')
    && modeOpts.join('|').includes('JD 定向组卷'), JSON.stringify(modeOpts))
  ok('开场模式默认选中标准面试', await page.locator('.mode-dialog .mode-item.on').innerText().then(t => t.includes('标准面试')))
  await page.screenshot({ path: '.playwright-ui/pages-mode-dialog.png' })
  await page.getByRole('button', { name: '取消' }).click()
  let closed = true
  try { await page.locator('.mode-dialog').waitFor({ state: 'hidden', timeout: 4000 }) } catch { closed = false }
  ok('取消后弹层关闭', closed)
  ok('用户端关键页无控制台报错', errors.length === 0, errors.slice(0, 3).join(' | '))

  // ---- 移动端 390：四个页面 + 登录页不横向溢出 ----
  await page.setViewportSize({ width: 390, height: 844 })
  for (const p of ['/history', '/review', '/growth', '/weakness', '/plans', '/review-queue', '/papers']) {
    await page.goto(UI + p, { waitUntil: 'networkidle' })
    await page.waitForTimeout(600)
    const ov = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)
    ok('390 ' + p + ' 无横向溢出', ov <= 1, 'overflow=' + ov)
    ok('390 ' + p + ' 无右栏', await page.evaluate(() => !document.querySelector('aside.rail')))
  }
  // 退出后看移动端登录页（清本地会话）
  await page.evaluate(() => { localStorage.clear(); sessionStorage.clear() })
  await page.goto(UI + '/login', { waitUntil: 'networkidle' })
  await page.waitForTimeout(600)
  ok('390 登录页无横向溢出', await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1))
  await page.screenshot({ path: '.playwright-ui/pages-login-390.png' })

  // ---- 管理端 ----
  await page.setViewportSize({ width: 1440, height: 900 })
  await page.goto(UI + '/login', { waitUntil: 'networkidle' })
  await page.locator('.form-box input').first().fill('admin@interview.local')
  await page.locator('.form-box input[type=password]').first().fill('admin123')
  await page.getByRole('button', { name: /登\\s*录/ }).click()
  await page.waitForURL('**/admin', { timeout: 20000 })
  await page.waitForTimeout(1200)
  const adminText = await page.evaluate(() => document.body.innerText)
  ok('管理端四 Tab（岗位/题库/知识库/JD 定向组卷）', adminText.includes('岗位') && adminText.includes('题库')
    && adminText.includes('知识库') && adminText.includes('JD 定向组卷'))
  ok('管理端无横向溢出', await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1))
  await page.screenshot({ path: '.playwright-ui/pages-admin.png', fullPage: true })

  const failed = results.filter(r => !r.pass)
  const payload = JSON.stringify({ total: results.length, failed: failed.length, fails: failed.slice(0, 8), results })
  return 'PAGES-B64 ' + btoa(unescape(encodeURIComponent(payload)))
}`

run(['open', `${UI}/login`])
const out = run(['run-code', script])
run(['close'])

const m = out.match(/PAGES-B64 ([A-Za-z0-9+/=]+)/)
if (!m) {
  console.log(out.split('\n').slice(-25).join('\n'))
  console.error('页面巡检脚本异常，未返回结果')
  process.exit(1)
}
const { total, failed, fails, results } = JSON.parse(Buffer.from(m[1], 'base64').toString('utf8'))
for (const r of results) console.log(`  ${r.pass ? '✓' : '✗'} ${r.name}${r.pass ? '' : ' — ' + r.extra}`)
console.log(`\n结果：${total - failed} 通过 / ${failed} 失败`)
// 收尾清理：删除巡检账号的会话并注销（尽力而为，不影响断言结果）
try {
  await api('DELETE', '/sessions', { token: seed.token })
  await api('POST', '/auth/deactivate', { token: seed.token })
} catch { /* 清理失败不改变测试结论 */ }
if (failed) { console.log('失败项：'); fails.forEach(f => console.log('  - ' + f.name + ' ' + f.extra)); process.exit(1) }
console.log('全部通过 ✅')
