/**
 * AI 模拟面试平台 — UI 回归冒烟（验收固化）
 * 运行：node smoke/smoke-ui.mjs   （需后端 8081 + 前端 dev 5174 已启动，且已安装 playwright-cli）
 * 流程：UI 注册新账号 → 岗位选择 → 开场 → 3 轮问答 → 提前结束 → 生成报告 → 落在报告页
 * 说明：浏览器进程生命周期跟随本脚本（单进程内 open→run-code→close），截图存 .playwright-ui/
 */
import { spawnSync } from 'node:child_process'
import { existsSync } from 'node:fs'
import { join } from 'node:path'

const UI = process.env.UI_BASE || 'http://127.0.0.1:5174'
const ts = Date.now()
const EMAIL = `smoke-ui-${ts}@test.local`

// 直调 CLI 的 js 入口（免 shell，多行 script 参数不会被拆）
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
    const r = spawnSync(process.execPath, [CLI, ...args], { encoding: 'utf8', maxBuffer: 20 * 1024 * 1024 })
    return (r.stdout || '') + (r.stderr || '')
  }
  // 兜底：走 shell（多行 script 可能被拆参，仅作后备）
  const r = spawnSync('playwright-cli', args, { shell: true, encoding: 'utf8', maxBuffer: 20 * 1024 * 1024 })
  return (r.stdout || '') + (r.stderr || '')
}

const script = `async page => {
  const ts = ${ts}
  // ---- 注册（UI 注册 Tab，新账号保证无历史会话）----
  await page.getByRole('tab', { name: '注册' }).click()
  const panel = page.getByRole('tabpanel', { name: '注册' })
  await panel.locator('input').nth(0).fill('smoke-ui-${ts}@test.local')
  await panel.locator('input[type=password]').fill('smoke12345')
  await panel.locator('input').nth(2).fill('UI冒烟')
  await panel.getByRole('button', { name: '注册并登录' }).click()
  await page.waitForURL('**/positions', { timeout: 20000 })

  // ---- 岗位选择 ----
  await page.getByRole('button', { name: '开始模拟面试' }).first().waitFor({ timeout: 15000 })
  await page.screenshot({ path: '.playwright-ui/ui-1-positions.png', fullPage: true })
  await page.getByRole('button', { name: '开始模拟面试' }).first().click()
  // 2026-12-21 起开场前先选模式（标准 5 题 / 快速 3 题 / 压力面），默认标准直接开始
  await page.getByRole('button', { name: '开始面试', exact: true }).waitFor({ timeout: 8000 })
  await page.getByRole('button', { name: '开始面试', exact: true }).click()
  await page.waitForURL('**/interview/**', { timeout: 20000 })
  await page.getByRole('button', { name: '提交定稿' }).waitFor({ timeout: 10000 })
  await page.waitForTimeout(800)
  await page.screenshot({ path: '.playwright-ui/ui-2-interview.png', fullPage: true })

  // ---- 3 轮问答（主问 + 追问1 + 追问2，追问链关闭推进 Q2）----
  const ta = page.locator('textarea')
  for (let i = 1; i <= 3; i++) {
    await ta.fill('UI 冒烟第 ' + i + ' 轮：叶子节点构成有序双向链表，利于范围扫描。')
    await page.getByRole('button', { name: '提交定稿' }).click()
    await page.waitForTimeout(1800)
  }
  await page.screenshot({ path: '.playwright-ui/ui-3-answered.png', fullPage: true })

  // ---- 提前结束（B2）----
  await page.getByRole('button', { name: '提前结束本场' }).click()
  await page.getByRole('button', { name: '确认结束' }).click()
  await page.waitForTimeout(1200)
  await page.screenshot({ path: '.playwright-ui/ui-4-pending.png', fullPage: true })

  // ---- 生成报告（已异步化：页面轮询落定后再截图） ----
  await page.getByRole('button', { name: '生成报告' }).click()
  await page.waitForURL('**/report/**', { timeout: 30000 })
  await page.locator('.score, .el-result__title').first().waitFor({ timeout: 20000 })
  await page.waitForFunction(
    () => document.body.innerText.includes('综合得分') || document.body.innerText.includes('生成失败'),
    null, { timeout: 150000 })
  await page.waitForTimeout(1500)
  await page.screenshot({ path: '.playwright-ui/ui-5-report.png', fullPage: true })
  if (!page.url().includes('/report/')) throw new Error('未到达报告页: ' + page.url())
  return 'UI-SMOKE-OK ' + page.url()
}`

console.log('== UI 冒烟开始 ==')
console.log(run(['open', `${UI}/login`]).includes('Page Title') ? '浏览器已打开' : '浏览器打开异常（继续尝试）')

const out = run(['run-code', script])
const ok = out.includes('UI-SMOKE-OK')
console.log(ok ? out.match(/UI-SMOKE-OK.*/)?.[0] : out.split('\n').slice(-8).join('\n'))

run(['close'])
console.log(`\n结果：${ok ? '全部通过 ✅' : '失败 ❌'}`)
process.exit(ok ? 0 : 1)
