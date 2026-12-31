// 多轮对话办理 E2E（助学金）：
// 用户提出办理 → Agent 追问缺失信息 → 用户回答 → Agent 抽取进插槽/草稿 → 再追问 → 信息齐全 → 生成申请表 → 用户确认提交
const BASE = process.env.E2E_BASE || 'http://localhost:8080/api/v1'
const results = []
let createdApplicationId = null
let createdSessionId = null

function check(name, ok, detail) {
  results.push({ name, ok, detail })
  console.log(`${ok ? 'PASS' : 'FAIL'} | ${name} | ${detail ?? ''}`)
}

async function api(path, { token, method = 'GET', body } = {}) {
  const headers = { 'Content-Type': 'application/json' }
  if (token) headers.Authorization = `Bearer ${token}`
  const response = await fetch(`${BASE}${path}`, {
    method, headers, body: body ? JSON.stringify(body) : undefined
  })
  const text = await response.text()
  let json = null
  try { json = JSON.parse(text) } catch { json = { raw: text } }
  return { status: response.status, json }
}

async function chatStream(token, sessionId, question, timeoutMs = 150000) {
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), timeoutMs)
  const events = []
  try {
    const url = `${BASE}/chat/stream?sessionId=${sessionId}&question=${encodeURIComponent(question)}&token=${encodeURIComponent(token)}`
    const res = await fetch(url, { headers: { Accept: 'text/event-stream' }, signal: controller.signal })
    const reader = res.body.getReader()
    const decoder = new TextDecoder()
    let buffer = ''
    let finished = false
    while (!finished) {
      const { value, done } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      let idx
      while ((idx = buffer.indexOf('\n\n')) >= 0) {
        const raw = buffer.slice(0, idx)
        buffer = buffer.slice(idx + 2)
        let name = 'message'
        let data = ''
        for (const line of raw.split('\n')) {
          if (line.startsWith('event:')) name = line.slice(6).trim()
          else if (line.startsWith('data:')) data += line.slice(5).trim()
        }
        if (!name && !data) continue
        events.push({ name, data })
        if (name === 'done' || name === 'error') finished = true
      }
    }
  } finally {
    clearTimeout(timer)
  }
  return events
}

function eventData(events, name) {
  const found = events.filter((e) => e.name === name)
  if (!found.length) return null
  try { return JSON.parse(found[found.length - 1].data) } catch { return null }
}

function answerOf(events) {
  return events.filter((e) => e.name === 'chunk').map((e) => {
    try { return JSON.parse(e.data).delta || '' } catch { return '' }
  }).join('')
}

async function lastAssistant(sessionId, token) {
  const { json } = await api(`/chat/sessions/${sessionId}/messages`, { token })
  return (json?.data || []).filter((m) => m.role === 'assistant').pop()
}

const { json: loginJson } = await api('/auth/login', {
  method: 'POST', body: { username: '2025520537', password: 'Student@2026' }
})
const token = loginJson?.data?.token
check('登录学生账号', !!token)

const { json: sessionJson } = await api('/chat/sessions', { token, method: 'POST' })
createdSessionId = sessionJson?.data?.id
check('创建会话', !!createdSessionId, `sessionId=${createdSessionId}`)

// ---------- Turn 1：提出办理助学金 → Agent 追问缺失信息 ----------
{
  const events = await chatStream(token, createdSessionId, '我要办理国家助学金')
  const link = eventData(events, 'apply_link')
  const answer = answerOf(events)
  const done = eventData(events, 'done')
  check('T1 生成草稿并携带 apply_link', !!link && link.formDraft?.itemId === 1
    && link.formDraft?.missingCount === 3
    && JSON.stringify(link.formDraft?.missingFields) === JSON.stringify(['联系电话', '申请理由', '资助发放银行卡号']),
    `missing=${JSON.stringify(link?.formDraft?.missingFields)} path=${link?.path}`)
  check('T1 Agent 主动追问缺失信息', !!answer && (answer.includes('联系电话') || answer.includes('申请理由')) && (answer.includes('补充') || answer.includes('提供') || answer.includes('请')),
    answer.replace(/\s+/g, ' ').slice(0, 120))
  check('T1 未谎称已提交', !answer.includes('已提交成功') && !!done, `messageId=${done?.messageId} latencyMs=${done?.latencyMs}`)
}

// ---------- Turn 2：只回答电话 → 抽取进插槽/草稿，继续追问剩余 ----------
{
  const events = await chatStream(token, createdSessionId, '联系电话是13800001111')
  const link = eventData(events, 'apply_link')
  const answer = answerOf(events)
  const done = eventData(events, 'done')
  check('T2 追问轮无需关键词也能命中待补全草稿', !!link && link.path === `/form?itemId=1&sessionId=${createdSessionId}`, link?.path)
  check('T2 电话已抽取，仍缺 申请理由/银行卡号',
    link?.formDraft?.missingCount === 2
    && JSON.stringify(link?.formDraft?.missingFields) === JSON.stringify(['申请理由', '资助发放银行卡号']),
    `missing=${JSON.stringify(link?.formDraft?.missingFields)}`)
  check('T2 继续追问剩余信息', !!answer && (answer.includes('申请理由') || answer.includes('银行卡')) && !answer.includes('已提交成功'),
    answer.replace(/\s+/g, ' ').slice(0, 120))
  check('T2 正常结束', !!done)
  const { json: draftJson } = await api(`/biz/items/1/form-draft?sessionId=${createdSessionId}`, { token })
  const values = draftJson?.data?.values || {}
  check('T2 草稿已保存电话并标记对话填充', values.phone === '13800001111'
    && (draftJson?.data?.chatFilledKeys || []).includes('phone'),
    `phone=${values.phone} chatFilledKeys=${JSON.stringify(draftJson?.data?.chatFilledKeys)}`)
}

// ---------- Turn 3：补齐申请理由与银行卡号 → 信息齐全 ----------
{
  const events = await chatStream(token, createdSessionId,
    '申请理由：家里今年遭受洪灾，父母务农收入减少，经济困难。资助发放银行卡号是6222021234567890123')
  const link = eventData(events, 'apply_link')
  const answer = answerOf(events)
  const done = eventData(events, 'done')
  check('T3 两项信息抽取后草稿齐全（ready=true）', link?.formDraft?.ready === true
    && link?.formDraft?.missingCount === 0 && (link?.formDraft?.fieldCount || 0) >= 9,
    `fieldCount=${link?.formDraft?.fieldCount} missing=${JSON.stringify(link?.formDraft?.missingFields)}`)
  check('T3 提示核对并确认提交', !!answer && (answer.includes('确认') || answer.includes('提交') || answer.includes('核对'))
    && !answer.includes('已提交成功'), answer.replace(/\s+/g, ' ').slice(0, 140))
  check('T3 正常结束', !!done)
  const { json: draftJson } = await api(`/biz/items/1/form-draft?sessionId=${createdSessionId}`, { token })
  const draft = draftJson?.data
  const values = draft?.values || {}
  check('T3 理由与银行卡号写入草稿',
    values.bankCard === '6222021234567890123' && String(values.reason || '').includes('洪灾')
    && (draft?.chatFilledKeys || []).includes('reason') && (draft?.chatFilledKeys || []).includes('bankCard'),
    `bankCard=${values.bankCard} reason=${String(values.reason || '').slice(0, 20)} chatFilledKeys=${JSON.stringify(draft?.chatFilledKeys)}`)
  check('T3 草稿视图 ready 且缺失为空', draft?.ready === true && (draft?.missingFields || []).length === 0)
}

// ---------- Turn 4：用户在表单页核对确认（材料确认 + 提交） ----------
{
  const { json: draftJson } = await api(`/biz/items/1/form-draft?sessionId=${createdSessionId}`, { token })
  const values = draftJson?.data?.values || {}
  const submitValues = { ...values }
  const { json: ok } = await api('/biz/items/1/applications', {
    token, method: 'POST',
    body: { values: submitValues, providedMaterials: ['国家助学金申请表', '身份证复印件'], sessionId: createdSessionId }
  })
  createdApplicationId = ok?.data?.applicationId
  check('表单页确认提交成功（对话收集的字段全部落入办件）', ok?.code === 0 && ok?.data?.duplicate === false && !!createdApplicationId,
    `appNo=${ok?.data?.appNo} appId=${createdApplicationId}`)
  const { json: cleared } = await api(`/biz/items/1/form-draft?sessionId=${createdSessionId}`, { token })
  check('提交成功后草稿清除', cleared?.code === 0 && cleared?.data === null)
}

const failed = results.filter((r) => !r.ok)
console.log(`\nSUMMARY: ${results.length - failed.length}/${results.length} passed`)
console.log(`CLEANUP_IDS: sessionId=${createdSessionId} applicationId=${createdApplicationId}`)
process.exit(failed.length ? 1 : 0)
