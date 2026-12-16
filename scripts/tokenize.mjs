/**
 * 设计 token 收敛迁移脚本（#19）
 * 用法：node scripts/tokenize.mjs [--dry]
 * 规则：
 *   1. 只替换「值位置」的 hex —— 自定义属性定义行（--xxx: #hex）原样保留
 *   2. LoginView.vue 整文件排除（渐变是独立定稿视觉，不进 token 体系）
 *   3. 只映射跨文件复用的语义色；一次性视觉值保留 hex
 */
import { readFileSync, writeFileSync, readdirSync, statSync } from 'node:fs'
import { join } from 'node:path'

const SRC = new URL('../interview-frontend/src', import.meta.url).pathname.replace(/^\/([A-Z]:)/, '$1')
const DRY = process.argv.includes('--dry')
const EXCLUDE = new Set(['LoginView.vue'])

// 语义映射（大小写不敏感，3 位 hex 不参与——全部映射值为 6 位）
const MAP = {
  '1C1C1B': 'var(--scoot-black)',
  'FFE900': 'var(--scoot-yellow)',
  'E8D400': 'var(--scoot-yellow-hover)',
  'A69A00': 'var(--scoot-yellow-text)',
  '4A4A45': 'var(--scoot-ink-strong)',
  '55554F': 'var(--scoot-ink-nav)',
  '6B6B66': 'var(--scoot-ink-body)',
  '8A8A84': 'var(--scoot-ink-muted)',
  'A5A59E': 'var(--scoot-ink-faint)',
  'E4E1D4': 'var(--scoot-surface-rail)',
  'F8F7F3': 'var(--scoot-surface-canvas)',
  'F0EEE5': 'var(--scoot-surface-head)',
  'EFEDE3': 'var(--scoot-surface-hover)',
  'F4F3EE': 'var(--scoot-surface-inset)',
  '33332F': 'var(--scoot-track)',
  'B4AF9B': 'var(--scoot-line-strong)',
  'C9C9C3': 'var(--scoot-line-mid)',
  'D6D2C4': 'var(--scoot-line-soft)',
  'E6E3D8': 'var(--scoot-line-card)',
  'E1DED2': 'var(--scoot-line-head)',
  'F0F0EE': 'var(--scoot-line-hair)',
  '67C23A': 'var(--scoot-ok)',
  'E6A23C': 'var(--scoot-warn)',
  'C0C4CC': 'var(--scoot-gone)',
  '2E7D32': 'var(--scoot-ok-text)',
  '8A6D1A': 'var(--scoot-warn-text)',
}

const files = []
const walk = (d) => readdirSync(d, { withFileTypes: true }).forEach(e => {
  const p = join(d, e.name)
  if (e.isDirectory()) walk(p)
  else if ((p.endsWith('.vue') || p.endsWith('.css')) && !EXCLUDE.has(e.name)) files.push(p)
})
walk(SRC)

// 保护 --xxx: #hex 定义片段（含组件级 EP 变量赋值），占位后还原
const DEF_RE = /--[\w-]+\s*:\s*#[0-9a-fA-F]{3,8}\b/g
let total = 0
for (const f of files) {
  const raw = readFileSync(f, 'utf8')
  const kept = []
  let text = raw.replace(DEF_RE, m => { kept.push(m); return `@@KEEP${kept.length - 1}@@` })
  let n = 0
  for (const [hex, token] of Object.entries(MAP)) {
    text = text.replace(new RegExp('#' + hex + '\\b', 'gi'), () => { n++; return token })
  }
  text = text.replace(/@@KEEP(\d+)@@/g, (_, i) => kept[Number(i)])
  if (n && !DRY) writeFileSync(f, text)
  if (n) { console.log(`${String(n).padStart(3)}  ${f.split(/[\\/]/).pop()}`); total += n }
}
console.log(DRY ? `[dry-run] 将替换 ${total} 处` : `共替换 ${total} 处 / ${files.length} 文件扫描`)
