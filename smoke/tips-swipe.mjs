/**
 * 小贴士拖拽切换冒烟（#12）。
 * 运行：node smoke/tips-swipe.mjs    （需前端 5174 已启动）
 */
import { spawnSync } from 'node:child_process'
import { existsSync } from 'node:fs'
import { join } from 'node:path'

const UI = process.env.UI_BASE || 'http://127.0.0.1:5174'
const CLI = [
  join(process.env.APPDATA || '', 'npm/node_modules/@playwright/cli/playwright-cli.js'),
  'C:/Users/lenovo/AppData/Roaming/npm/node_modules/@playwright/cli/playwright-cli.js'
].find(p => p && existsSync(p))
if (!CLI) throw new Error('未找到 playwright-cli')

const run = (args) => {
  const r = spawnSync(process.execPath, [CLI, ...args], { encoding: 'utf8', maxBuffer: 20 * 1024 * 1024 })
  return (r.stdout || '') + (r.stderr || '')
}

const script = `async page => {
  await page.goto('${UI}/login')
  await page.locator('input[type=email]:visible').fill('admin@interview.local')
  await page.locator('input[type=password]:visible').fill('admin123')
  await page.getByRole('button', { name: /登/ }).click()
  await page.waitForURL('**/admin', { timeout: 20000 })
  await page.waitForSelector('.tip-body', { timeout: 10000 })

  const body = page.locator('.tip-body')
  const text = page.locator('.tip-text')
  const dotIndex = async () => page.locator('.tip-dots .dot.on').evaluate(el => Array.from(el.parentNode.children).indexOf(el))

  const t0 = await text.innerText()
  const i0 = await dotIndex()

  const box = await body.boundingBox()
  const y = box.y + box.height / 2
  await page.mouse.move(box.x + box.width - 16, y)
  await page.mouse.down()
  await page.mouse.move(box.x + 16, y, { steps: 8 })
  await page.mouse.up()
  await page.waitForTimeout(420)
  const t1 = await text.innerText()
  const i1 = await dotIndex()

  await body.click()
  await page.waitForTimeout(420)
  const t2 = await text.innerText()
  const i2 = await dotIndex()

  const box2 = await body.boundingBox()
  const y2 = box2.y + box2.height / 2
  await page.mouse.move(box2.x + 16, y2)
  await page.mouse.down()
  await page.mouse.move(box2.x + box2.width - 16, y2, { steps: 8 })
  await page.mouse.up()
  await page.waitForTimeout(420)
  const t3 = await text.innerText()
  const i3 = await dotIndex()

  const total = await page.locator('.tip-dots .dot').count()
  const ok = t0 !== t1 && t1 !== t2 && t3 === t1
    && i1 === (i0 + 1) % total
    && i2 === (i0 + 2) % total
    && i3 === i1
  return (ok ? 'TIPS-SWIPE-OK ' : 'TIPS-SWIPE-FAIL ') + JSON.stringify({ i0, i1, i2, i3, total })
}`

console.log('== 小贴士拖拽冒烟 ==')
console.log(run(['open', `${UI}/login`]).includes('Page Title') ? '浏览器已打开' : '浏览器打开异常（继续尝试）')
const out = run(['run-code', script])
const line = out.split('\n').find(l => l.includes('TIPS-SWIPE-')) || out.split('\n').slice(-6).join('\n')
console.log(line)
run(['close'])
if (!line.includes('TIPS-SWIPE-OK')) process.exit(1)
console.log('全部通过 ✅')
