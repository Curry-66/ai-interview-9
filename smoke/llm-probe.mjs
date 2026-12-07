/**
 * DeepSeek 真实调用探针：注册 → 建会话 → 提交答案 → 等真实追问生成 → 打印 AI 原文
 * 运行：node smoke/llm-probe.mjs（需后端 8081 已启动且 provider=deepseek）
 */
const BASE = 'http://127.0.0.1:8081/api/v1'
const ts = Date.now()
const EMAIL = `llm-probe-${ts}@test.local`

const api = async (method, path, { body, token } = {}) => {
  const resp = await fetch(BASE + path, {
    method,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) },
    body: body ? JSON.stringify(body) : undefined
  })
  const text = await resp.text()
  let data = null
  try { data = JSON.parse(text) } catch { data = text }
  return { status: resp.status, data }
}

const main = async () => {
  const reg = await api('POST', '/auth/register', { body: { email: EMAIL, password: 'password123', displayName: 'LLM探针' } })
  if (reg.status >= 300) throw new Error('register failed: ' + JSON.stringify(reg))
  const token = reg.data.token
  console.log('[1] 注册 OK, role =', reg.data.role)

  const pos = await api('GET', '/positions', { token })
  console.log('[2] 岗位:', pos.data.map(p => `${p.name}(aiAvailable=${p.aiAvailable})`).join(' / '))
  if (!pos.data.some(p => p.aiAvailable)) throw new Error('C4: aiAvailable=false，DeepSeek key 未生效？')

  const s = await api('POST', '/sessions', { body: { positionId: pos.data[0].id }, token })
  if (s.status !== 201) throw new Error('create session failed: ' + s.status + ' ' + JSON.stringify(s.data))
  console.log('[3] 会话', s.data.id, '创建，题数', s.data.questionItems.length)
  const item = s.data.questionItems[0]
  console.log('    主问：', item.rounds[0].content.slice(0, 60), '...')

  const t0 = Date.now()
  const ans = await api('POST', `/sessions/${s.data.id}/answers`, {
    body: { questionItemId: item.id, content: 'B+树把所有数据放在叶子节点并用双向链表串联，范围查询直接沿链表扫描；而哈希索引等值查询 O(1) 但不支持范围和排序。InnoDB 为什么选 B+树主要就是范围扫描和磁盘 IO 模型匹配。', answerToken: crypto.randomUUID(), clientVersion: s.data.version },
    token
  })
  if (ans.status !== 201) throw new Error('answer failed: ' + ans.status + ' ' + JSON.stringify(ans.data))
  console.log('[4] 答案已定稿（201），追问状态:', ans.data.followUpState)

  // 真实 LLM 是同步调用：201 响应里应直接带 READY + 追问内容；若 PENDING/FAILED 再轮询兜底
  let followUp = ans.data.followUpState === 'READY' ? ans.data.followUpContent : null
  for (let i = 0; !followUp && i < 15; i++) {
    if (ans.data.followUpState === 'FAILED') break
    await new Promise(r => setTimeout(r, 2000))
    const d = await api('GET', `/sessions/${s.data.id}`, { token })
    const cur = d.data.questionItems.find(q => q.id === item.id)
    const fu = cur.rounds.filter(r => r.role === 'INTERVIEWER' && r.seq > 0).pop()
    if (fu && fu.content) followUp = fu.content
  }
  if (!followUp) throw new Error('未收到追问（followUpState=' + ans.data.followUpState + '，检查后端日志 C1/C2）')
  console.log(`[5] DeepSeek 真实追问（耗时 ${Math.round((Date.now() - t0) / 1000)}s）：\n    ${followUp}`)
  console.log('LLM-PROBE-OK')
}

main().catch(e => { console.error('LLM-PROBE-FAIL:', e.message); process.exit(1) })
