/**
 * 真实 LLM 全链路演练：注册 → 5 题全答（跟随追问链）→ 结束 → 生成报告 → 打印报告摘要
 * 运行：node smoke/llm-full.mjs（需后端 8081 且 provider=deepseek）
 */
const BASE = 'http://127.0.0.1:8081/api/v1'
const EMAIL = `llm-full-${Date.now()}@test.local`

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

const ANSWERS = [
  'B+树叶子节点用双向链表串联支持范围扫描，哈希不支持范围；InnoDB 磁盘 IO 模型下 B+树矮胖能减少树高和 IO 次数。',
  '我用 Redis 缓存热点数据，防击穿用互斥锁重建热点 key，防雪崩用过期时间加随机抖动，一致性用先更新库再删缓存。',
  '选读已提交配合乐观锁版本号，后写提交时检测到 version 变化直接失败重读重试，避免后写覆盖先写。',
  '先压测定位慢查询，加覆盖索引后 QPS 提升 3 倍，用 explain 验证走索引，再限制返回字段减少网络传输。',
  '先澄清需求边界，把未录入和零分在数据层拆成两个状态位，阶段性保存走草稿态，最终确认才落终态并锁版本。'
]

const main = async () => {
  const reg = await api('POST', '/auth/register', { body: { email: EMAIL, password: 'password123', displayName: '杜彬' } })
  const token = reg.data.token
  const H = () => ({ Authorization: 'Bearer ' + token })

  const pos = (await api('GET', '/positions', { token })).data[0]
  const s = await api('POST', '/sessions', { body: { positionId: pos.id }, token })
  if (s.status !== 201) throw new Error('create failed: ' + s.status)
  console.log('[1] 会话', s.data.id, '（岗位:', pos.name + '）')

  let version = s.data.version
  let answeredRounds = 0
  for (const item of s.data.questionItems) {
    let cur = item
    for (let guard = 0; guard < 4; guard++) {
      const r = await api('POST', `/sessions/${s.data.id}/answers`, {
        body: { questionItemId: cur.id, content: ANSWERS[cur.questionIndex - 1] || ANSWERS[0], answerToken: crypto.randomUUID(), clientVersion: version },
        token
      })
      if (r.status !== 201) throw new Error('answer failed: ' + r.status + ' ' + JSON.stringify(r.data))
      version = r.data.sessionVersion ?? version
      answeredRounds++
      if (r.data.sessionFinished) break
      if (r.data.nextQuestionItemId && r.data.nextQuestionItemId !== cur.id) {
        cur = s.data.questionItems.find(q => q.id === r.data.nextQuestionItemId)
        break
      }
      if (r.data.followUpState !== 'READY') break
      cur = { ...cur, id: cur.id }   // 追问轮仍是本题，继续作答同一 questionItemId
      if (guard === 3) break
    }
    console.log(`    题${item.questionIndex} 完成`)
  }

  // 若全部答完会话已自动结转；finish 容忍 409
  const fin = await api('POST', `/sessions/${s.data.id}/finish`, { token })
  console.log('[2] 结束:', fin.status === 200 ? 'OK' : `(${fin.status}，已自动结转)`)

  const t0 = Date.now()
  const rep = await api('POST', `/sessions/${s.data.id}/report`, { token })
  if (rep.status !== 200) throw new Error('report failed: ' + rep.status + ' ' + JSON.stringify(rep.data))
  const p = rep.data.payload ?? rep.data
  console.log(`[3] DeepSeek 报告（${Math.round((Date.now() - t0) / 1000)}s，共 ${answeredRounds} 轮作答）：`)
  console.log('    总分:', rep.data.totalScore, '/ 5 · 计分题数:', rep.data.answeredCount)
  console.log('    四维:', Object.entries(p.contentScores ?? {}).map(([k, v]) => `${k}=${v.score}`).join(' '))
  console.log('    亮点:', (p.highlights ?? []).slice(0, 2).join(' / '))
  console.log('    不足:', (p.weaknesses ?? []).slice(0, 2).join(' / '))
  console.log('    计划:', (p.plan ?? []).map(x => x.topic).join(' / '))
  console.log('    逐题:', (p.perQuestion ?? []).map(x => `题${x.questionIndex}=${x.score ?? 'null'}`).join(' '))
  console.log('LLM-FULL-OK')
}

main().catch(e => { console.error('LLM-FULL-FAIL:', e.message); process.exit(1) })
