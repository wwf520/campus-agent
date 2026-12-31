// 对话直接填表闭环 E2E：
// 1) 对话抽取槽位 → 会话表单草稿（Redis）→ apply_link 指向 /form?itemId&sessionId
// 2) 表单页读取草稿（归属校验）、回填字段与缺失项
// 3) 提交统一走 ApplicationSubmitService：必填/格式 → 资格校验 → 材料完整性 → 建办件（含结构化 form_data）
// 4) submitApplication 工具不再写库，只做预检并返回待确认入口
const BASE = process.env.E2E_BASE || 'http://localhost:8083/api/v1'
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
  return json?.data?.token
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

const student = await login('2025520537', 'Student@2026')
const other = await login('2025520999', 'Campus@2026')
const admin = await login('ADMIN001', 'Admin@2026')
check('登录三类账号', !!student && !!other && !!admin)

// ---------- 1. 对话：办理助学金 → 草稿 + apply_link ----------
let link = null
let draft = null
{
  const { json: sessionJson } = await api('/chat/sessions', { token: student, method: 'POST' })
  createdSessionId = sessionJson?.data?.id
  check('创建会话', !!createdSessionId, `sessionId=${createdSessionId}`)

  const events = await chatStream(student, createdSessionId, '我是2023级计算机学院的学生，家里经济困难，特别困难认定已通过，想申请国家助学金')
  const names = events.map((e) => e.name)
  check('SSE 收到 apply_link 与 done', names.includes('apply_link') && names.includes('done'), names.join(','))
  link = eventData(events, 'apply_link')
  const fd = link?.formDraft
  check('apply_link 携带表单草稿摘要', !!fd && fd.itemId === 1 && typeof fd.fieldCount === 'number' && typeof fd.missingCount === 'number',
    `fieldCount=${fd?.fieldCount} missingCount=${fd?.missingCount} missing=${JSON.stringify(fd?.missingFields)}`)
  check('apply_link.path 指向 /form 并带 sessionId', link?.path === `/form?itemId=1&sessionId=${createdSessionId}`, link?.path)
  check('apply_link 保留材料清单入口', link?.materialsPath === '/materials?itemId=1', link?.materialsPath)
  const done = eventData(events, 'done')
  check('回答正常结束', !!done && done.refused === false, `messageId=${done?.messageId} latencyMs=${done?.latencyMs}`)

  // 历史回放：消息 retrievalInfo 持久化 applyLink
  const { json: msgJson } = await api(`/chat/sessions/${createdSessionId}/messages`, { token: student })
  const assistant = (msgJson?.data || []).filter((m) => m.role === 'assistant').pop()
  let info = null
  try { info = JSON.parse(assistant?.retrievalInfo || '{}') } catch { info = null }
  check('历史消息持久化带草稿的 applyLink', info?.applyLink?.path === `/form?itemId=1&sessionId=${createdSessionId}` && !!info?.applyLink?.formDraft,
    `path=${info?.applyLink?.path}`)
}

// ---------- 2. 表单页读取草稿 ----------
{
  const { json } = await api(`/biz/items/1/form-draft?sessionId=${createdSessionId}`, { token: student })
  draft = json?.data
  check('读取会话表单草稿', json?.code === 0 && !!draft, `fieldCount=${draft?.fieldCount} missing=${JSON.stringify(draft?.missingFields)}`)
  const values = draft?.values || {}
  check('档案预填项写入草稿（困难等级/年级）', values.difficultyLevel === '特别困难' && values.grade === '2023',
    `difficultyLevel=${values.difficultyLevel} grade=${values.grade}`)
  check('对话填充字段被标记', Array.isArray(draft?.chatFilledKeys) && draft.chatFilledKeys.length > 0,
    JSON.stringify(draft?.chatFilledKeys))
  check('缺失必填项为 联系电话/申请理由/银行卡号',
    JSON.stringify(draft?.missingFields || []) === JSON.stringify(['联系电话', '申请理由', '资助发放银行卡号']),
    JSON.stringify(draft?.missingFields))
  check('草稿未标记 ready', draft?.ready === false && draft?.formDraft?.ready === false)

  const { json: forbidden } = await api(`/biz/items/1/form-draft?sessionId=${createdSessionId}`, { token: other })
  check('他人不能读取该会话草稿', forbidden?.code !== 0, `code=${forbidden?.code} msg=${forbidden?.message}`)
  const { json: forbiddenDelete } = await api(`/biz/items/1/form-draft?sessionId=${createdSessionId}`, { token: other, method: 'DELETE' })
  check('他人不能清除该会话草稿', forbiddenDelete?.code !== 0, `code=${forbiddenDelete?.code}`)
}

// ---------- 3. 提交：必填/格式 → 资格 → 材料 双预检 ----------
const completeValues = {
  name: '李文锐',
  studentNo: '2025520537',
  grade: '2023',
  college: draft?.values?.college || '',
  enrollmentStatus: draft?.values?.enrollmentStatus || '在籍',
  difficultyLevel: '特别困难',
  phone: '13800001111',
  reason: '家庭经济困难，特申请国家助学金用于支付学费与生活费',
  bankCard: '6222021234567890123'
}
{
  // 3.1 缺必填项
  const { json: missingField } = await api('/biz/items/1/applications', {
    token: student, method: 'POST',
    body: { values: { ...completeValues, reason: '' }, providedMaterials: ['国家助学金申请表', '身份证复印件'], sessionId: createdSessionId }
  })
  check('缺必填项被拦截', missingField?.code !== 0 && String(missingField?.message).includes('申请理由'), missingField?.message)

  // 3.2 资格校验：另一位同学（困难等级未认定）申请助学金被拦截
  const { json: ineligible } = await api('/biz/items/1/applications', {
    token: other, method: 'POST',
    body: {
      values: {
        name: '测试同学', studentNo: '2025520999', grade: '2023', college: '计算机学院',
        enrollmentStatus: '在读', difficultyLevel: '未认定',
        phone: '13800002222', reason: '家庭经济困难，申请国家助学金以缓解压力', bankCard: '6222021234567890999'
      },
      providedMaterials: ['国家助学金申请表', '身份证复印件']
    }
  })
  check('资格校验拦截（困难等级未认定）', ineligible?.code !== 0 && String(ineligible?.message).includes('困难等级'), ineligible?.message)

  // 3.3 材料完整性：未声明已备材料被拦截
  const { json: noMaterials } = await api('/biz/items/1/applications', {
    token: student, method: 'POST',
    body: { values: completeValues, providedMaterials: [], sessionId: createdSessionId }
  })
  check('材料完整性拦截（缺申请表/身份证复印件）',
    noMaterials?.code !== 0 && String(noMaterials?.message).includes('材料不完整')
      && String(noMaterials?.message).includes('国家助学金申请表') && String(noMaterials?.message).includes('身份证复印件'),
    noMaterials?.message)

  // 3.4 正常提交：条件满足、材料已声明
  const { json: ok } = await api('/biz/items/1/applications', {
    token: student, method: 'POST',
    body: { values: completeValues, providedMaterials: ['国家助学金申请表', '身份证复印件'], sessionId: createdSessionId }
  })
  createdApplicationId = ok?.data?.applicationId
  check('完整表单提交成功（结构化办件）', ok?.code === 0 && ok?.data?.duplicate === false && !!ok?.data?.appNo,
    `appNo=${ok?.data?.appNo} appId=${createdApplicationId}`)
  check('提交返回状态机初始值', ok?.data?.status === 1 && ok?.data?.currentStepNo === 1 && !!ok?.data?.deadlineDate,
    `status=${ok?.data?.status} step=${ok?.data?.currentStepNo} deadline=${ok?.data?.deadlineDate}`)

  // 3.5 提交成功后草稿已清理
  const { json: cleared } = await api(`/biz/items/1/form-draft?sessionId=${createdSessionId}`, { token: student })
  check('提交成功后会话草稿已清除', cleared?.code === 0 && cleared?.data === null, `data=${JSON.stringify(cleared?.data)}`)

  // 3.6 重复提交返回原办件
  const { json: dup } = await api('/biz/items/1/applications', {
    token: student, method: 'POST',
    body: { values: completeValues, providedMaterials: ['国家助学金申请表', '身份证复印件'] }
  })
  check('重复提交返回原办件', dup?.code === 0 && dup?.data?.duplicate === true && dup?.data?.applicationId === createdApplicationId,
    `duplicate=${dup?.data?.duplicate} appNo=${dup?.data?.appNo}`)
}

// ---------- 4. 工具：submitApplication 只预检不写库 ----------
{
  const leaveArgs = encodeURIComponent(JSON.stringify({ itemCode: 'LEAVE_APPLY' }))
  const { json: tool } = await api(`/chat/tool?name=submitApplication&args=${leaveArgs}`, { token: admin, method: 'POST' })
  const inner = tool?.data?.outputJson ? JSON.parse(tool.data.outputJson) : null
  check('submitApplication 工具不写库（管理员无学籍表单 → 缺参提示且不建办件）',
    tool?.code === 0 && tool?.data?.success === false && inner?.code === 'INVALID_ARGS'
      && String(inner?.message).includes('表单还缺必填项') && inner?.data?.confirmRequired === true,
    `${inner?.code} | ${inner?.message}`)

  const prefillArgs = encodeURIComponent(JSON.stringify({ itemCode: 'LEAVE_APPLY', leaveType: '病假' }))
  const { json: prefill } = await api(`/chat/tool?name=prefillForm&args=${prefillArgs}`, { token: admin, method: 'POST' })
  const prefillInner = prefill?.data?.outputJson ? JSON.parse(prefill.data.outputJson) : null
  check('prefillForm 工具写入草稿预览（无会话仅预览）',
    prefill?.code === 0 && prefill?.data?.success === true && prefillInner?.data?.values?.leaveType === '病假',
    `values.leaveType=${prefillInner?.data?.values?.leaveType} path=${prefillInner?.data?.path}`)
}

const failed = results.filter((r) => !r.ok)
console.log(`\nSUMMARY: ${results.length - failed.length}/${results.length} passed`)
console.log(`CLEANUP_IDS: sessionId=${createdSessionId} applicationId=${createdApplicationId}`)
process.exit(failed.length ? 1 : 0)
