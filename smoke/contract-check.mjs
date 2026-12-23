/**
 * 契约一致性校验：运行时 springdoc 生成的 /v3/api-docs 与手维护的 docs/openapi.yaml
 * 的「路径 + HTTP 方法」集合必须完全一致（两边互查差集）。
 * 运行：node smoke/contract-check.mjs （需后端 8081 已启动）
 */
const API_DOCS = process.env.API_BASE || 'http://127.0.0.1:8081'
const YAML_PATH = new URL('../docs/openapi.yaml', import.meta.url)
const fs = await import('node:fs')

let failures = 0
const check = (name, cond, extra) => {
  console.log(`  ${cond ? '✓' : '✗'} ${name}${cond ? '' : '  ' + extra}`)
  if (!cond) failures++
}

const stripPrefix = (p) => p.replace(/^\/api\/v1/, '')

// 运行时契约
const runtime = await (await fetch(API_DOCS + '/v3/api-docs')).json()
const runtimeOps = new Map()
for (const [path, ops] of Object.entries(runtime.paths || {})) {
  for (const m of ['get', 'post', 'put', 'delete', 'patch']) {
    if (ops[m]) {
      const key = stripPrefix(path) + ' ' + m.toUpperCase()
      runtimeOps.set(key, ops[m].summary || '')
    }
  }
}

// 手维护契约（按缩进解析，不引 yaml 依赖）
const yamlOps = new Map()
let currentPath = null
for (const line of fs.readFileSync(YAML_PATH, 'utf8').split(/\r?\n/)) {
  const pm = line.match(/^  (\/\S+):\s*$/)
  if (pm) { currentPath = pm[1]; continue }
  const mm = line.match(/^    (get|post|put|delete|patch):\s*$/)
  if (mm && currentPath) yamlOps.set(currentPath + ' ' + mm[1].toUpperCase(), null)
}

check('springdoc 生成了运行时契约', runtimeOps.size > 0, `n=${runtimeOps.size}`)
check('openapi.yaml 路径数 45 / 操作数 61',
  yamlOps.size === 61, `n=${yamlOps.size}`)
check('运行时与手维护契约操作数一致', runtimeOps.size === yamlOps.size,
  `runtime=${runtimeOps.size} yaml=${yamlOps.size}`)

const onlyRuntime = [...runtimeOps.keys()].filter(k => !yamlOps.has(k))
const onlyYaml = [...yamlOps.keys()].filter(k => !runtimeOps.has(k))
check('运行时没有 yaml 之外的多余接口', onlyRuntime.length === 0, JSON.stringify(onlyRuntime))
check('yaml 没有运行时缺失的接口', onlyYaml.length === 0, JSON.stringify(onlyYaml))

// 抽查关键接口语义仍在（键格式与映射一致：路径 方法）
for (const key of ['/me/weaknesses GET', '/me/plans POST', '/sessions/{sessionId}/report POST']) {
  check(`关键接口在运行时契约中：${key}`, runtimeOps.has(key), '')
}

console.log(`\n结果：${runtimeOps.size} 个运行时操作对比 ${yamlOps.size} 个手维护操作，${failures === 0 ? '全部一致 ✅' : failures + ' 项不一致 ❌'}`)
process.exit(failures === 0 ? 0 : 1)
