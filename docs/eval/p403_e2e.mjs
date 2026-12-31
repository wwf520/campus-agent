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

let sessionId = null
async function ask(token, question) {
  if (!sessionId) {
    const created = await api('/chat/sessions', { token, method: 'POST', body: {} })
    sessionId = created.json.data.id
  }
  const response = await fetch(`${BASE}/chat/stream?token=${encodeURIComponent(token)}&sessionId=${sessionId}&question=${encodeURIComponent(question)}`)
  const body = await response.text()
  return { refused: body.includes('"refused":true'), answered: body.includes('"refused":false') }
}

async function findQuestion(token, keyword) {
  const { json } = await api(`/admin/unmatched/questions?keyword=${encodeURIComponent(keyword)}&page=1&size=10`, { token })
  return json.data.records.find(q => q.question.includes('天气')) || null
}

const admin = await login('ADMIN001', 'Admin@2026')
const student = await login('2025520537', 'Student@2026')

// 1. 拒答 → 聚合新增
let questionId = null
{
  const r1 = await ask(admin, '今天天气怎么样？')
  check('首问被拒答', r1.refused, `refused=${r1.refused}`)
  await new Promise(r => setTimeout(r, 400))
  const row = await findQuestion(admin, '天气')
  questionId = row?.id
  check('未命中问题聚合生成', !!row && row.occurCount === 1 && (row.reason === 1 || row.reason === 2) && row.status === 0,
    `id=${row?.id} count=${row?.occurCount} reason=${row?.reasonText} status=${row?.statusText}`)

  const r2 = await ask(admin, '今天 天气怎么样')
  check('同义问法再次拒答', r2.refused, `refused=${r2.refused}`)
  await new Promise(r => setTimeout(r, 400))
  const row2 = await findQuestion(admin, '天气')
  check('归一化聚合频次+1', row2.occurCount === 2, `count=${row2.occurCount}`)
}

// 2. 处理闭环：已处理 → 再次出现自动重开
{
  const { json } = await api(`/admin/unmatched/questions/${questionId}/handle?status=1&note=${encodeURIComponent('补充常见问题：天气查询不属于校园事务')}`, {
    token: admin, method: 'POST'
  })
  check('标记已处理', json.code === 0, `code=${json.code}`)
  let row = await findQuestion(admin, '天气')
  check('处理信息可追踪', row.status === 1 && row.handlerName === '系统管理员' && row.handleNote.includes('天气查询'),
    `${row.statusText} by=${row.handlerName} note=${row.handleNote}`)

  const r3 = await ask(admin, '今天天气怎么样')
  check('处理后再次拒答', r3.refused, `refused=${r3.refused}`)
  await new Promise(r => setTimeout(r, 400))
  row = await findQuestion(admin, '天气')
  check('已处理问题再次出现自动重开', row.status === 0 && row.occurCount === 3,
    `status=${row.statusText} count=${row.occurCount}`)
}

// 3. 忽略后再次出现不重开
{
  await api(`/admin/unmatched/questions/${questionId}/handle?status=2&note=${encodeURIComponent('闲聊类问题')}`, {
    token: admin, method: 'POST'
  })
  await ask(admin, '今天天气怎么样？')
  await new Promise(r => setTimeout(r, 400))
  const row = await findQuestion(admin, '天气')
  check('忽略问题再次出现保持忽略', row.status === 2 && row.occurCount === 4,
    `status=${row.statusText} count=${row.occurCount}`)

  const { json } = await api(`/admin/unmatched/questions/${questionId}/reopen`, { token: admin, method: 'POST' })
  const reopened = await findQuestion(admin, '天气')
  check('重新打开', json.code === 0 && reopened.status === 0, `status=${reopened.statusText}`)
}

// 4. 统计与列表筛选
{
  const { json } = await api('/admin/unmatched/summary', { token: admin })
  const s = json.data
  check('统计汇总', s.pending >= 1 && s.totalOccur >= 4 && s.totalCount >= 1,
    `pending=${s.pending} handled=${s.handled} ignored=${s.ignored} occur=${s.totalOccur}`)
  const { json: pendingPage } = await api('/admin/unmatched/questions?status=0&page=1&size=10', { token: admin })
  check('待处理筛选', pendingPage.data.records.every(r => r.status === 0), `rows=${pendingPage.data.records.length}`)
  const { json: kw } = await api('/admin/unmatched/questions?keyword=' + encodeURIComponent('天气') + '&page=1&size=10', { token: admin })
  check('关键词搜索', kw.data.records.length >= 1, `rows=${kw.data.records.length}`)
}

// 5. 权限
{
  const { json } = await api('/admin/unmatched/questions?page=1&size=5', { token: student })
  check('学生禁入未命中分析', json.code === 40300, `${json.code}`)
}

// 6. 演示数据：无匹配流程（原因 3）与聚合留存
{
  await ask(admin, '校园卡丢失如何补办？')
  await new Promise(r => setTimeout(r, 400))
  const { json } = await api('/admin/unmatched/questions?page=1&size=10', { token: admin })
  const card = json.data.records.find(q => q.question.includes('校园卡'))
  check('无匹配流程问题聚合（原因3）', !!card && card.status === 0 && card.reason === 3,
    `${card?.question} count=${card?.occurCount} reason=${card?.reasonText}`)

  const { json: summaryJson } = await api('/admin/unmatched/summary', { token: admin })
  const s = summaryJson.data
  check('聚合数据留存用于演示', s.totalCount >= 2 && s.pending >= 2 && s.totalOccur >= 5,
    `count=${s.totalCount} pending=${s.pending} occur=${s.totalOccur}`)
}

const failed = results.filter(r => !r.ok)
console.log(`\n==== ${results.length - failed.length}/${results.length} PASS ====`)
if (failed.length) {
  console.log('FAILED:', JSON.stringify(failed, null, 2))
  process.exit(1)
}
