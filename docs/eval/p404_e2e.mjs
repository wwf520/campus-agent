const BASE = 'http://localhost:8083/api/v1'
const results = []

function check(name, ok, detail) {
  results.push({ name, ok, detail })
  console.log(`${ok ? 'PASS' : 'FAIL'} | ${name} | ${detail}`)
}

async function api(path, { token, method = 'GET', body } = {}) {
  const headers = { 'Content-Type': 'application/json' }
  if (token) headers.Authorization = `Bearer ${token}`
  const response = await fetch(`${BASE}${path}`, {
    method,
    headers,
    body: body ? JSON.stringify(body) : undefined
  })
  const text = await response.text()
  let json = null
  try { json = JSON.parse(text) } catch { json = { raw: text } }
  return { status: response.status, json }
}

async function login(username, password) {
  const { json } = await api('/auth/login', { method: 'POST', body: { username, password } })
  return json.data.token
}

async function askAndFeedback(token, question) {
  const created = await api('/chat/sessions', { token, method: 'POST', body: {} })
  const sessionId = created.json.data.id
  const response = await fetch(`${BASE}/chat/stream?token=${encodeURIComponent(token)}&sessionId=${sessionId}&question=${encodeURIComponent(question)}`)
  const body = await response.text()
  const matches = [...body.matchAll(/"messageId":(\d+)/g)]
  const messageId = matches.length ? Number(matches[matches.length - 1][1]) : null
  return { messageId, refused: body.includes('"refused":true') }
}

const admin = await login('ADMIN001', 'Admin@2026')
const student = await login('2025520537', 'Student@2026')

// 1. 产生一条带引用的问答并提交好评，供列表关联展示
let answeredMessageId = null
{
  const r = await askAndFeedback(admin, '国家助学金的资助标准是多少？')
  answeredMessageId = r.messageId
  check('新问答完成并拿到消息ID', !!answeredMessageId && !r.refused, `messageId=${answeredMessageId}`)
  const { json } = await api(`/chat/messages/${answeredMessageId}/feedback?rating=1&tags=${encodeURIComponent('准确')}&comment=${encodeURIComponent('引用清晰')}`, {
    token: admin, method: 'POST'
  })
  check('提交用户评价', json.code === 0, `code=${json.code}`)
}

// 2. 问答日志列表与关联评价
{
  const { json } = await api('/admin/logs/qa?page=1&size=10', { token: admin })
  const rows = json.data.records
  check('问答日志分页', json.code === 0 && rows.length >= 5, `total=${json.data.total}`)
  const target = rows.find(r => r.messageId === answeredMessageId)
  check('日志关联评价', !!target && target.feedbackRating === 1 && target.intentText === '政策咨询',
    `${target?.question} | ${target?.intentText} | rating=${target?.feedbackRating}`)
  check('日志含耗时与状态', rows.every(r => r.answerStatusText && r.latencyMs != null), 'ok')
}

// 3. 筛选
{
  const { json } = await api('/admin/logs/qa?answerStatus=2&page=1&size=10', { token: admin })
  check('按低置信筛选', json.data.records.length >= 1 && json.data.records.every(r => r.answerStatus === 2),
    `rows=${json.data.records.length}`)
  const { json: kw } = await api('/admin/logs/qa?keyword=' + encodeURIComponent('天气') + '&page=1&size=10', { token: admin })
  check('关键词筛选', kw.data.records.length >= 1 && kw.data.records[0].question.includes('天气'), `rows=${kw.data.records.length}`)
  const { json: intent } = await api('/admin/logs/qa?intent=OTHER&page=1&size=10', { token: admin })
  check('意图筛选', intent.data.records.every(r => r.intent === 'OTHER'), `rows=${intent.data.records.length}`)
}

// 4. 日志详情
{
  const { json: list } = await api('/admin/logs/qa?answerStatus=1&page=1&size=10', { token: admin })
  const normal = list.data.records.find(r => r.messageId != null) || list.data.records[0]
  const { json } = await api(`/admin/logs/qa/${normal.id}`, { token: admin })
  const detail = json.data
  check('详情含 Top 召回', Array.isArray(detail.topChunks) && detail.topChunks.length >= 1,
    `chunks=${detail.topChunks?.length}`)
  check('详情含引用条款', Array.isArray(detail.references) && detail.references.length >= 1,
    `${detail.references?.[0]?.docTitle} ${detail.references?.[0]?.clauseNo}`)
  check('详情含回答片段', !!detail.answerSnippet && detail.answerSnippet.length > 10,
    `len=${detail.answerSnippet?.length}`)
  check('详情含反馈', detail.feedback && detail.feedback.rating === 1, `rating=${detail.feedback?.rating}`)
}

// 5. 用户评价列表
{
  const { json } = await api('/admin/logs/feedback?rating=1&page=1&size=10', { token: admin })
  check('评价列表（好评筛选）', json.data.records.length >= 1 && json.data.records.every(r => r.rating === 1),
    `rows=${json.data.records.length}`)
  check('评价关联回答片段', json.data.records.every(r => r.messageSnippet == null || r.messageSnippet.length > 0), 'ok')
}

// 6. 评测批次
{
  const { json } = await api('/admin/logs/eval/batches', { token: admin })
  const batches = json.data
  const p111 = batches.find(b => b.batchNo.startsWith('P1-11-'))
  check('评测批次存在', !!p111, `batches=${batches.length}`)
  check('四方案聚合', p111 && p111.schemes.length === 4 && p111.schemes.every(s => s.hitRate != null),
    p111?.schemes.map(s => `${s.scheme}:${s.hitRate}%`).join(', '))
}

// 7. 权限
{
  const { json } = await api('/admin/logs/qa?page=1&size=5', { token: student })
  check('学生禁入日志页', json.code === 40300, `${json.code}`)
}

const failed = results.filter(r => !r.ok)
console.log(`\n==== ${results.length - failed.length}/${results.length} PASS ====`)
if (failed.length) {
  console.log('FAILED:', JSON.stringify(failed, null, 2))
  process.exit(1)
}
