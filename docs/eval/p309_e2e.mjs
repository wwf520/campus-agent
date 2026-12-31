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

const student = await login('2025520537', 'Student@2026')
const admin = await login('ADMIN001', 'Admin@2026')

// 1. 我的办件列表
{
  const { json } = await api('/biz/applications?page=1&size=10', { token: student })
  const rows = json.data.records
  check('我的办件列表', json.code === 0 && rows.length >= 2, `total=${json.data.total}, rows=${rows.length}`)
  const passed = rows.find(r => r.appNo === 'AP202612100853061464')
  const cancelled = rows.find(r => r.appNo === 'AP202612100853539295')
  check('已通过办件组装', passed && passed.statusText === '已通过' && passed.progressPercent === 100 && passed.totalSteps === 5,
    `${passed?.statusText} progress=${passed?.progressPercent} steps=${passed?.currentStepNo}/${passed?.totalSteps} actions=${JSON.stringify(passed?.allowedActions)}`)
  check('已取消办件组装', cancelled && cancelled.statusText === '已取消' && cancelled.allowedActions.length === 0,
    `${cancelled?.statusText} actions=${JSON.stringify(cancelled?.allowedActions)}`)
  check('列表itemName', !!passed?.itemName, `${passed?.itemName}`)
}

// 2. 状态筛选
{
  const { json } = await api('/biz/applications?status=3&page=1&size=10', { token: student })
  check('状态筛选已通过', json.data.records.length === 1 && json.data.records[0].status === 3, `rows=${json.data.records.length}`)
  const { json: empty } = await api('/biz/applications?status=4&page=1&size=10', { token: student })
  check('状态筛选已驳回为空', empty.data.records.length === 0, `rows=${empty.data.records.length}`)
  const { json: kw } = await api('/biz/applications?keyword=' + encodeURIComponent('助学金') + '&page=1&size=10', { token: student })
  check('关键词搜索事项名', kw.data.records.length === 1 && kw.data.records[0].itemName.includes('助学金'), `rows=${kw.data.records.length}`)
}

// 3. 已通过办件时间线
{
  const { json } = await api('/biz/applications/2/timeline', { token: student })
  const events = json.data.events
  const types = events.map(e => e.type)
  check('助学金时间线事件序列', JSON.stringify(types) === JSON.stringify(['SUBMIT', 'APPROVE', 'APPROVE', 'APPROVE', 'APPROVE', 'APPROVE']),
    types.join(','))
  check('终审事件remark', events[5].description.includes('通过'), `${events[5].description}`)
}

// 4. 已取消办件时间线
{
  const { json } = await api('/biz/applications/3/timeline', { token: student })
  const types = json.data.events.map(e => e.type)
  check('请假时间线完整动作', JSON.stringify(types) === JSON.stringify(['SUBMIT', 'REJECT', 'RESUBMIT', 'TRANSFER', 'WITHDRAW']),
    types.join(','))
}

// 5. 提交新办件（触发 NODE_REACHED）
let newAppId = null
let newAppNo = null
{
  const { json: before } = await api('/biz/reminders/unread-count', { token: student })
  const beforeUnread = before.data.unread
  const { json } = await api('/biz/items/2/applications', {
    token: student,
    method: 'POST',
    body: {
      leaveType: '病假',
      timeRange: '12月15日至12月17日',
      reason: '感冒发热，需休息治疗',
      emergencyPhone: '13800001111'
    }
  })
  newAppId = json.data?.applicationId
  newAppNo = json.data?.appNo
  check('提交新办件', json.code === 0 && !json.data.duplicate, `appNo=${newAppNo}`)
  const { json: after } = await api('/biz/reminders/unread-count', { token: student })
  check('提交后未读提醒+1', after.data.unread === beforeUnread + 1, `${beforeUnread} -> ${after.data.unread}`)
  const { json: reminders } = await api(`/biz/reminders?applicationId=${newAppId}`, { token: student })
  check('提交生成节点提醒', reminders.data.length === 1 && reminders.data[0].reminderType === 'NODE_REACHED'
    && reminders.data[0].content.includes('已提交成功'), reminders.data[0]?.content)
}

// 6. 管理员同意推进 → 再次提醒
{
  const { json } = await api(`/biz/applications/${newAppId}/approve`, { token: admin, method: 'POST', body: {} })
  check('管理员同意推进', json.code === 0 && json.data.status === 2 && json.data.currentStepNo === 2, json.data?.message)
  const { json: reminders } = await api(`/biz/reminders?applicationId=${newAppId}`, { token: student })
  check('推进生成节点提醒', reminders.data.length === 2 && reminders.data[0].content.includes('第 2 步'), reminders.data[0]?.content)
}

// 7. 模拟临期：改近截止日期后手动扫描派发
{
  const { execSync } = await import('node:child_process')
  execSync(`"C:/Program Files/MySQL/MySQL Server 8.0/bin/mysql.exe" -uroot -p123456 -e "USE ca; UPDATE biz_application SET deadline_date = DATE_ADD(CURDATE(), INTERVAL 1 DAY) WHERE id = ${newAppId};"`)
  const { json } = await api('/biz/reminders/scan', { token: admin, method: 'POST', body: {} })
  check('临期扫描+派发', json.code === 0 && json.data.deadlineCreated === 1 && json.data.dispatched >= 1,
    JSON.stringify(json.data))
  const { json: reminders } = await api(`/biz/reminders?applicationId=${newAppId}`, { token: student })
  const deadline = reminders.data.find(r => r.reminderType === 'DEADLINE_SOON')
  check('DEADLINE_SOON 提醒创建并已发送', !!deadline && deadline.status === 1 && deadline.content.includes('剩余 1 天'),
    `${deadline?.statusText} | ${deadline?.content}`)
  const { json: again } = await api('/biz/reminders/scan', { token: admin, method: 'POST', body: {} })
  check('同日扫描幂等', again.data.deadlineCreated === 0, JSON.stringify(again.data))
}

// 8. 已读
{
  const { json: reminders } = await api(`/biz/reminders?applicationId=${newAppId}`, { token: student })
  const unreadOne = reminders.data.find(r => r.status !== 2)
  const { json: beforeCount } = await api('/biz/reminders/unread-count', { token: student })
  await api(`/biz/reminders/${unreadOne.id}/read`, { token: student, method: 'POST', body: {} })
  const { json: afterCount } = await api('/biz/reminders/unread-count', { token: student })
  check('标记已读', afterCount.data.unread === beforeCount.data.unread - 1, `${beforeCount.data.unread} -> ${afterCount.data.unread}`)
  const { json: list } = await api(`/biz/reminders?applicationId=${newAppId}`, { token: student })
  const read = list.data.find(r => r.id === unreadOne.id)
  check('已读状态回显', read.status === 2 && read.statusText === '已读', `${read.statusText}`)
}

// 9. 新办件时间线（含 CURRENT/DEADLINE）
{
  const { json } = await api(`/biz/applications/${newAppId}/timeline`, { token: student })
  const types = json.data.events.map(e => e.type)
  check('进行中时间线', JSON.stringify(types) === JSON.stringify(['SUBMIT', 'APPROVE', 'CURRENT', 'DEADLINE']),
    types.join(','))
  check('时间线允许动作', JSON.stringify(json.data.allowedActions.map(a => a.label)) === JSON.stringify(['撤回']),
    JSON.stringify(json.data.allowedActions))
}

// 10. 学生调用扫描接口被拒
{
  const { json } = await api('/biz/reminders/scan', { token: student, method: 'POST', body: {} })
  check('学生禁调扫描接口', json.code === 40300, `${json.code} ${json.message}`)
}

// 11. 撤回清理
{
  const { json } = await api(`/biz/applications/${newAppId}/withdraw`, { token: student, method: 'POST', body: {} })
  check('撤回新办件', json.code === 0 && json.data.status === 6, json.data?.message)
  const { json: list } = await api('/biz/applications?page=1&size=10', { token: student })
  check('撤回后列表状态', list.data.records.some(r => r.applicationId === newAppId && r.status === 6), 'status=6')
}

const failed = results.filter(r => !r.ok)
console.log(`\n==== ${results.length - failed.length}/${results.length} PASS ====`)
if (failed.length) {
  console.log('FAILED:', JSON.stringify(failed, null, 2))
  process.exit(1)
}
