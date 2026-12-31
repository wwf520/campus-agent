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

// 触发一次真实问答（生成 qa_retrieval_log）
async function askStream(token, sessionId, question) {
  let response
  if (!sessionId) {
    const created = await api('/chat/sessions', { token, method: 'POST', body: { title: '驾驶舱E2E' } })
    sessionId = created.json.data.id
  }
  response = await fetch(`${BASE}/chat/stream?token=${encodeURIComponent(token)}&sessionId=${sessionId}&question=${encodeURIComponent(question)}`)
  const body = await response.text()
  const doneLine = body.split('\n').filter(l => l.startsWith('data:')).map(l => l.slice(5).trim()).filter(l => l.includes('"messageId"'))
  let answered = body.includes('"refused":false')
  return { sessionId, answered, doneEvent: doneLine.length ? doneLine[doneLine.length - 1].slice(0, 120) : '' }
}

const admin = await login('ADMIN001', 'Admin@2026')
const student = await login('2025520537', 'Student@2026')

// 1. 管理员获取驾驶舱
let dashboard
{
  const { json } = await api('/admin/dashboard', { token: admin })
  dashboard = json.data
  check('驾驶舱接口', json.code === 0 && !!dashboard.metrics, `code=${json.code}`)
  const m = dashboard.metrics
  check('四指标字段', ['consultTotal','applicationTotal','hitRate','avgHandleText'].every(k => k in m),
    `咨询=${m.consultTotal} 办件=${m.applicationTotal} 命中率=${m.hitRate} 时限=${m.avgHandleText}`)
  check('趋势 7 天', dashboard.trend.dates.length === 7 && dashboard.trend.consult.length === 7,
    dashboard.trend.dates.join(','))
  check('状态分布', Array.isArray(dashboard.statusDistribution) && dashboard.statusDistribution.length > 0,
    JSON.stringify(dashboard.statusDistribution.map(x => x.name + ':' + x.value)))
  check('意图分布', Array.isArray(dashboard.intentDistribution) && dashboard.intentDistribution.length > 0,
    JSON.stringify(dashboard.intentDistribution.map(x => x.name + ':' + x.value)))
  check('热门事项', Array.isArray(dashboard.topItems) && dashboard.topItems.length > 0,
    JSON.stringify(dashboard.topItems.map(x => x.name + ':' + x.value)))
  check('运行概况', dashboard.extras.kbActive >= 1, JSON.stringify(dashboard.extras))
  check('平均办理时限有值', dashboard.metrics.avgHandleMinutes != null, `${m.avgHandleMinutes} 分钟`)
}

// 2. 学生访问被拒
{
  const { json } = await api('/admin/dashboard', { token: student })
  check('学生禁入驾驶舱', json.code === 40300, `${json.code} ${json.message}`)
}

// 3. 触发真实问答 → 检索日志落库 → 命中率变化
{
  const beforeTotal = dashboard.metrics.hitLogTotal
  const chat = await askStream(admin, null, '国家助学金的申请条件是什么？')
  check('真实问答完成', chat.answered, `session=${chat.sessionId} done=${chat.doneEvent}`)
  await new Promise(r => setTimeout(r, 500))
  const { json } = await api('/admin/dashboard', { token: admin })
  const m = json.data.metrics
  check('问答日志已落库', m.hitLogTotal === beforeTotal + 1 || m.hitLogTotal > beforeTotal,
    `${beforeTotal} -> ${m.hitLogTotal}`)
  check('命中率可计算', m.hitRate != null, `${m.hitRate}% (${m.hitLogHit}/${m.hitLogTotal})`)
}

const failed = results.filter(r => !r.ok)
console.log(`\n==== ${results.length - failed.length}/${results.length} PASS ====`)
if (failed.length) {
  console.log('FAILED:', JSON.stringify(failed, null, 2))
  process.exit(1)
}
