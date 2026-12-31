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

const admin = await login('ADMIN001', 'Admin@2026')
const student = await login('2025520537', 'Student@2026')

// ============ P4-05 用户与权限 ============
{
  const { json } = await api('/admin/users?page=1&size=10', { token: admin })
  const rows = json.data.records
  check('用户分页与角色组装', json.code === 0 && rows.length >= 2 && rows.every(r => Array.isArray(r.roles)),
    `total=${json.data.total}`)
  const stu = rows.find(r => r.studentNo === '2025520537')
  check('学籍扩展字段回显', !!stu && stu.major != null && stu.roles.some(r => r.roleCode === 'STUDENT'),
    `major=${stu?.major} roles=${stu?.roles.map(r => r.roleCode).join(',')}`)

  const { json: kw } = await api('/admin/users?keyword=2025520537&page=1&size=10', { token: admin })
  check('用户关键词搜索', kw.data.records.length === 1, `rows=${kw.data.records.length}`)
  const { json: byRole } = await api('/admin/users?roleId=3&page=1&size=10', { token: admin })
  check('按角色筛选', byRole.data.records.every(r => r.roles.some(role => role.id === 3)), `rows=${byRole.data.records.length}`)
}

// 编辑学籍扩展字段（className）并恢复
{
  const { json: before } = await api('/admin/users?keyword=2025520537&page=1&size=5', { token: admin })
  const original = before.data.records[0]
  const originalClass = original.className || ''
  const testClass = '计科（3+2）2023级-03班'
  const { json } = await api(`/admin/users/${original.id}`, {
    token: admin, method: 'PUT', body: { className: testClass }
  })
  const { json: after } = await api('/admin/users?keyword=2025520537&page=1&size=5', { token: admin })
  check('编辑学籍扩展字段', json.code === 0 && after.data.records[0].className === testClass,
    `className=${after.data.records[0].className}`)
}

// 角色菜单分配即时生效
{
  const { json: menus } = await api('/admin/menus', { token: admin })
  const findMenu = (nodes) => {
    for (const node of nodes) {
      if (node.menuName === '我的办件') return node
      const child = findMenu(node.children || [])
      if (child) return child
    }
    return null
  }
  const target = findMenu(menus.data)
  check('菜单树含我的办件', !!target, `menuId=${target?.id}`)

  const { json: roleMenus } = await api('/admin/roles/1/menus', { token: admin })
  const originalIds = roleMenus.data
  const without = originalIds.filter(id => id !== target.id)
  await api('/admin/roles/1/menus', { token: admin, method: 'PUT', body: { menuIds: without } })

  const menuNames = (nodes, acc = []) => {
    for (const node of nodes) {
      acc.push(node.name)
      menuNames(node.children || [], acc)
    }
    return acc
  }
  const { json: studentMenus } = await api('/menus/me', { token: student })
  const namesAfterRemove = menuNames(studentMenus.data)
  check('移除菜单后即时生效', namesAfterRemove.length > 0 && !namesAfterRemove.includes('我的办件'),
    `menus=${namesAfterRemove.join(',')}`)

  await api('/admin/roles/1/menus', { token: admin, method: 'PUT', body: { menuIds: originalIds } })
  const { json: restored } = await api('/menus/me', { token: student })
  check('恢复菜单即时生效', menuNames(restored.data).includes('我的办件'), '回复')
  const { json: keepMenus } = await api('/admin/roles/1/menus', { token: admin })
  check('角色菜单ID回读', keepMenus.data.length === originalIds.length, `count=${keepMenus.data.length}`)
}

// 角色分配即时生效（学生临时加 STAFF 再还原）
{
  const { json: stuPage } = await api('/admin/users?keyword=2025520537&page=1&size=5', { token: admin })
  const stuId = stuPage.data.records[0].id
  const originalRoleIds = stuPage.data.records[0].roles.map(r => r.id)
  await api(`/admin/users/${stuId}/roles`, { token: admin, method: 'PUT', body: { roleIds: [...originalRoleIds, 2] } })
  const relogin = await api('/auth/login', { method: 'POST', body: { username: '2025520537', password: 'Student@2026' } })
  const roleCodes = relogin.json.data.user.roles
  check('角色分配重新登录生效', roleCodes.includes('STAFF'), roleCodes.join(','))
  await api(`/admin/users/${stuId}/roles`, { token: admin, method: 'PUT', body: { roleIds: originalRoleIds } })
  const again = await api('/auth/login', { method: 'POST', body: { username: '2025520537', password: 'Student@2026' } })
  check('角色还原', !again.json.data.user.roles.includes('STAFF'), again.json.data.user.roles.join(','))
}

// 权限边界
{
  const { json } = await api('/admin/users?page=1&size=5', { token: student })
  check('学生禁入用户管理', json.code === 40300, `${json.code}`)
}

// ============ P4-06 知识库浏览 ============
{
  const { json } = await api('/kb/browse/documents?page=1&size=10', { token: student })
  check('生效文件目录', json.code === 0 && json.data.records.length >= 1,
    `docs=${json.data.records.length} title=${json.data.records[0]?.title}`)
  const docId = json.data.records[0].id
  const { json: detail } = await api(`/kb/browse/documents/${docId}/chunks`, { token: student })
  check('条款原文列表', detail.code === 0 && detail.data.chunks.length >= 5,
    `chunks=${detail.data.chunks.length}`)
  const sixth = detail.data.chunks.find(c => c.clauseNo === '第六条')
  check('条款含锚点ID与内容', !!sixth && sixth.id > 0 && sixth.content.length > 10,
    `${sixth?.clauseNo} id=${sixth?.id}`)
  const { json: missing } = await api('/kb/browse/documents/99999/chunks', { token: student })
  check('不存在文件报错', missing.code === 40400, `${missing.code}`)
  const { json: adminList } = await api('/kb/documents?page=1&size=5', { token: student })
  check('管理端文档列表仍受控', adminList.code === 40300, `${adminList.code}`)
}

// ============ P4-07 历史会话 ============
{
  const { json } = await api('/chat/sessions', { token: admin })
  check('会话列表', json.code === 0 && json.data.length >= 1, `sessions=${json.data.length}`)
  const sessionId = json.data[0].id
  const { json: messages } = await api(`/chat/sessions/${sessionId}/messages`, { token: admin })
  check('消息恢复', messages.code === 0 && Array.isArray(messages.data), `messages=${messages.data.length}`)
  const { json: other } = await api(`/chat/sessions/${sessionId}/messages`, { token: student })
  check('会话归属保护', other.code === 40300, `${other.code}`)
}

const failed = results.filter(r => !r.ok)
console.log(`\n==== ${results.length - failed.length}/${results.length} PASS ====`)
if (failed.length) {
  console.log('FAILED:', JSON.stringify(failed, null, 2))
  process.exit(1)
}
