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

async function matchProcess(token, query) {
  const { json } = await api(`/chat/tool?name=matchProcess&args=${encodeURIComponent(JSON.stringify({ query }))}`, {
    token, method: 'POST'
  })
  return json.data
}

const admin = await login('ADMIN001', 'Admin@2026')
const student = await login('2025520537', 'Student@2026')

// 1. 完整度
let originalKeywords = ''
{
  const { json } = await api('/biz/items/1/completeness', { token: admin })
  const data = json.data
  check('完整度接口', json.code === 0 && data.total === 8, `percent=${data.percent} ok=${data.okCount}/${data.total}`)
  check('助学金完整度 100%', data.percent === 100 && data.missing.length === 0, `missing=${JSON.stringify(data.missing)}`)

  const { json: detail } = await api('/biz/items/1', { token: admin })
  originalKeywords = detail.data.item.matchKeywords || ''
  check('事项含学年与版本', detail.data.item.academicYear === '2025-2026' && detail.data.item.version === 1,
    `${detail.data.item.academicYear} v${detail.data.item.version}`)
}

// 2. 学年筛选
{
  const { json } = await api('/biz/items?page=1&size=10&academicYear=2025-2026', { token: admin })
  check('学年筛选命中', json.data.total >= 2, `total=${json.data.total}`)
  const { json: empty } = await api('/biz/items?page=1&size=10&academicYear=2026-2027', { token: admin })
  check('新学年为空', empty.data.total === 0, `total=${empty.data.total}`)
}

// 3. 材料配置变更 → 材料清单联动
let createdMaterialId = null
{
  const { json: before } = await api('/biz/items/1/checklist', { token: student })
  const beforeCount = before.data.items.length
  const { json } = await api('/biz/items/1/materials', {
    token: admin,
    method: 'POST',
    body: { materialName: '家庭经济困难佐证补充材料', copies: 1, obtainWay: '学院开具', needSeal: 0, required: 1, sortNo: 9 }
  })
  createdMaterialId = json.data.id
  check('新增材料配置', json.code === 0 && !!createdMaterialId, `materialId=${createdMaterialId}`)

  const { json: after } = await api('/biz/items/1/checklist', { token: student })
  const added = after.data.items.find(item => item.name === '家庭经济困难佐证补充材料')
  check('清单同步新增材料', after.data.items.length === beforeCount + 1 && !!added && added.status === 'TODO',
    `${beforeCount} -> ${after.data.items.length}, status=${added?.status}`)

  await api(`/biz/items/materials/${createdMaterialId}`, { token: admin, method: 'DELETE' })
  const { json: restored } = await api('/biz/items/1/checklist', { token: student })
  check('删除材料后清单恢复', restored.data.items.length === beforeCount && !restored.data.items.some(i => i.name === '家庭经济困难佐证补充材料'),
    `items=${restored.data.items.length}`)
}

// 4. 匹配关键词变更 → 智能匹配联动（tool 接口为管理端联调入口）
{
  const before = await matchProcess(admin, '助学贷款')
  check('关键词未配置时不匹配', before.success === false, `${before.code} ${before.message}`)

  const { json: detail } = await api('/biz/items/1', { token: admin })
  const item = detail.data.item
  await api('/biz/items/1', {
    token: admin,
    method: 'PUT',
    body: { ...item, matchKeywords: `${originalKeywords},助学贷款` }
  })

  const after = await matchProcess(admin, '助学贷款')
  const output = after.outputJson ? JSON.parse(after.outputJson) : {}
  const names = (output.data?.items || []).map(i => i.itemName)
  check('配置关键词后匹配成功', after.success === true && names.some(n => n.includes('助学金')), names.join(','))

  await api('/biz/items/1', {
    token: admin,
    method: 'PUT',
    body: { ...item, matchKeywords: originalKeywords }
  })
  const restored = await matchProcess(admin, '助学贷款')
  check('恢复关键词后不再匹配', restored.success === false, `${restored.code}`)
}

// 5. 新建事项完整度 0 → 删除
let testItemId = null
{
  const { json } = await api('/biz/items', {
    token: admin,
    method: 'POST',
    body: { itemCode: `P4_TEST_${Date.now()}`, itemName: 'P4 配置演练事项', categoryId: 1, academicYear: '2026-2027' }
  })
  testItemId = json.data?.id
  check('新建事项', json.code === 0 && !!testItemId, `itemId=${testItemId} year=${json.data?.academicYear}`)
  const { json: comp } = await api(`/biz/items/${testItemId}/completeness`, { token: admin })
  check('空配置完整度 0%', comp.data.percent === 0 && comp.data.missing.length === 8,
    `percent=${comp.data.percent} missing=${comp.data.missing.length}`)
  const { json: yearPage } = await api('/biz/items?page=1&size=10&academicYear=2026-2027', { token: admin })
  check('新学年筛选可见新事项', yearPage.data.total === 1, `total=${yearPage.data.total}`)
  await api(`/biz/items/${testItemId}`, { token: admin, method: 'DELETE' })
  const { json: after } = await api('/biz/items?page=1&size=10&academicYear=2026-2027', { token: admin })
  check('删除后学年为空', after.data.total === 0, `total=${after.data.total}`)
}

// 6. 权限
{
  const { json } = await api('/biz/items/1/completeness', { token: student })
  check('学生禁入完整度', json.code === 40300, `${json.code}`)
  const { json: write } = await api('/biz/items/1/materials', {
    token: student, method: 'POST', body: { materialName: '越权材料' }
  })
  check('学生禁写配置', write.code === 40300, `${write.code}`)
}

const failed = results.filter(r => !r.ok)
console.log(`\n==== ${results.length - failed.length}/${results.length} PASS ====`)
if (failed.length) {
  console.log('FAILED:', JSON.stringify(failed, null, 2))
  process.exit(1)
}
