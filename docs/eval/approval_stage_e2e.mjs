// 多阶段审批教师账户与流转 E2E：
// 账号：T2026003 李老师（学院初审·计算机学院）/ T2026004 周老师（学校复审·学生工作处）/
//       T2026005 吴老师（资助发放·学生资助管理中心）/ T2026006 郑老师（辅导员，绑定新学生 2025520538 王小明）
// 链路：学生提交 → 辅导员（未配承办部门节点）→ 学院初审（org1）→ 学校复审（org2）→ 结果公示（org2）→ 资助发放（org3）
//       以及请假：提交 → 辅导员审批（org NULL）→ 学院备案（org1）
import { execFileSync } from 'node:child_process'
import { existsSync, unlinkSync } from 'node:fs'
import { resolve } from 'node:path'

const BASE = process.env.E2E_BASE || 'http://localhost:8080/api/v1'
const MYSQL = 'C:/Program Files/MySQL/MySQL Server 8.0/bin/mysql.exe'
const results = []
const createdAppIds = []
const createdAttachmentIds = []

async function uploadEvidence(token, itemId, materialId, fileName, content, mimeType = 'application/pdf') {
  const form = new FormData()
  form.append('itemId', String(itemId))
  form.append('materialId', String(materialId))
  form.append('file', new Blob([content], { type: mimeType }), fileName)
  const response = await fetch(`${BASE}/biz/material-attachments`, {
    method: 'POST', headers: { Authorization: `Bearer ${token}` }, body: form
  })
  const text = await response.text()
  let json = null
  try { json = JSON.parse(text) } catch { json = { raw: text } }
  return { status: response.status, json }
}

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

async function login(username, password) {
  const { json } = await api('/auth/login', { method: 'POST', body: { username, password } })
  return json?.data?.token
}

async function ensureUser(adminToken, payload) {
  const created = await api('/admin/users', { token: adminToken, method: 'POST', body: payload })
  if (created.json?.code === 0) {
    return { id: created.json.data.id, created: true }
  }
  const key = payload.workNo || payload.studentNo
  const query = await api(`/admin/users?keyword=${encodeURIComponent(key)}&page=1&size=10`, { token: adminToken })
  const record = (query.json?.data?.records || []).find((row) => row.workNo === key || row.studentNo === key)
  if (!record) {
    throw new Error(`无法创建或定位用户 ${key}: ${JSON.stringify(created.json)}`)
  }
  const patch = {}
  if (payload.orgId !== undefined) patch.orgId = String(payload.orgId)
  if (payload.counselorId !== undefined) patch.counselorId = String(payload.counselorId)
  if (Object.keys(patch).length) {
    await api(`/admin/users/${record.id}`, { token: adminToken, method: 'PUT', body: patch })
  }
  return { id: record.id, created: false }
}

async function pendingHas(token, applicationId) {
  const { json } = await api('/biz/applications/pending?page=1&size=50', { token })
  return (json?.data?.records || []).some((row) => row.applicationId === applicationId)
}

async function approve(token, applicationId, remark) {
  return api(`/biz/applications/${applicationId}/approve?remark=${encodeURIComponent(remark || '')}`, {
    token, method: 'POST'
  })
}

const admin = await login('ADMIN001', 'Admin@2026')
check('管理员登录', !!admin)

// ---------- 1. 创建（或复用）各审批阶段教师账户与新学生 ----------
const zheng = await ensureUser(admin, { workNo: 'T2026006', realName: '郑老师（辅导员）', roleIds: [2], password: 'Teacher@2026' })
const li = await ensureUser(admin, { workNo: 'T2026003', realName: '李老师（学院初审）', roleIds: [2], orgId: 1, password: 'Teacher@2026' })
const zhou = await ensureUser(admin, { workNo: 'T2026004', realName: '周老师（学校复审）', roleIds: [2], orgId: 2, password: 'Teacher@2026' })
const wu = await ensureUser(admin, { workNo: 'T2026005', realName: '吴老师（资助发放）', roleIds: [2], orgId: 3, password: 'Teacher@2026' })
const wang = await ensureUser(admin, {
  studentNo: '2025520538', realName: '王小明', roleIds: [1], password: 'Student@2026',
  orgId: 1, grade: '2023', major: '计算机科学与技术', studentStatus: '在读', difficultyLevel: '2',
  counselorId: zheng.id
})
check('教师/学生账号就绪', !!zheng.id && !!li.id && !!zhou.id && !!wu.id && !!wang.id,
  `郑=${zheng.id} 李=${li.id} 周=${zhou.id} 吴=${wu.id} 学生=${wang.id}`)

const tokens = {
  zheng: await login('T2026006', 'Teacher@2026'),
  li: await login('T2026003', 'Teacher@2026'),
  zhou: await login('T2026004', 'Teacher@2026'),
  wu: await login('T2026005', 'Teacher@2026'),
  wang: await login('2025520538', 'Student@2026')
}
check('四类教师与新学生均可登录',
  !!(tokens.zheng && tokens.li && tokens.zhou && tokens.wu && tokens.wang))

const { json: menuJson } = await api('/menus/me', { token: tokens.li })
const menuText = JSON.stringify(menuJson?.data || [])
check('STAFF 角色菜单已配置（含 /applications）',
  menuJson?.code === 0 && menuText.includes('/applications'), menuText.slice(0, 120))

// ---------- 2. 助学金五阶段流转 ----------
const grantValues = {
  name: '王小明', studentNo: '2025520538', grade: '2023', college: '计算机科学与工程学院',
  enrollmentStatus: '在读', difficultyLevel: '困难',
  phone: '13800003333', reason: '家庭经济困难，申请国家助学金用于学费和生活费',
  bankCard: '6222021234567890538'
}
let grantAppId = null
{
  // 附件上传（本地对象存储降级）：先取材料清单找到需上传附件的材料
  const { json: checklistJson } = await api('/biz/items/1/checklist', { token: tokens.wang })
  const evidence = (checklistJson?.data?.items || []).find((m) => m.needUpload)
  check('材料清单包含需上传附件的材料', !!evidence && evidence.required === false,
    evidence ? `${evidence.name} id=${evidence.materialId}` : 'none')
  const evidenceMaterialId = evidence?.materialId
  const badUpload = await uploadEvidence(tokens.wang, 1, 1, 'not-allowed.pdf', 'x')
  check('非附件材料不允许上传', badUpload.json?.code !== 0, badUpload.json?.message)
  const badType = await uploadEvidence(tokens.wang, 1, evidenceMaterialId, 'evil.exe', 'x', 'application/octet-stream')
  check('不支持的文件类型被拒绝', badType.json?.code !== 0, badType.json?.message)
  const tempUpload = await uploadEvidence(tokens.wang, 1, evidenceMaterialId, '临时文件.pdf', 'TEMP')
  const tempId = tempUpload.json?.data?.attachmentId
  const tempDelete = await api(`/biz/material-attachments/${tempId}`, { token: tokens.wang, method: 'DELETE' })
  check('已上传未提交的佐证材料可删除', tempUpload.json?.code === 0 && !!tempId && tempDelete.json?.code === 0,
    `temp=${tempId}`)
  const uploadRes = await uploadEvidence(tokens.wang, 1, evidenceMaterialId, '低保证明.pdf', 'PDF-EVIDENCE-CONTENT')
  const evidenceAttachmentId = uploadRes.json?.data?.attachmentId
  if (evidenceAttachmentId) createdAttachmentIds.push(evidenceAttachmentId)
  check('学生上传佐证材料（本地存储降级）',
    uploadRes.json?.code === 0 && !!evidenceAttachmentId && uploadRes.json?.data?.fileName === '低保证明.pdf'
      && uploadRes.json?.data?.fileSize === 'PDF-EVIDENCE-CONTENT'.length,
    `id=${evidenceAttachmentId} size=${uploadRes.json?.data?.fileSize}`)

  const { json } = await api('/biz/items/1/applications', {
    token: tokens.wang, method: 'POST',
    body: {
      values: grantValues,
      providedMaterials: ['国家助学金申请表', '身份证复印件'],
      attachments: [{ materialId: evidenceMaterialId, attachmentId: evidenceAttachmentId }]
    }
  })
  grantAppId = json?.data?.applicationId
  if (grantAppId) createdAppIds.push(grantAppId)
  check('王小明提交助学金申请（携带佐证附件）', json?.code === 0 && json?.data?.status === 1 && json?.data?.currentStepNo === 1,
    `appNo=${json?.data?.appNo} appId=${grantAppId}`)

  // 审批页（办件详情）展示学生提交的表单信息与材料信息，且不再提供转交
  const { json: subDetail } = await api(`/biz/applications/${grantAppId}`, { token: tokens.zheng })
  const formFields = subDetail?.data?.formFields || []
  const materials = subDetail?.data?.materials || []
  check('审批页展示学生提交的申请表信息',
    subDetail?.code === 0 && subDetail?.data?.applicantName === '王小明'
      && formFields.some((f) => f.label === '联系电话' && f.value === '13800003333')
      && formFields.some((f) => f.label === '申请理由' && String(f.value).includes('国家助学金'))
      && formFields.some((f) => f.key === 'bankCard' && f.value === '6222021234567890538'),
    `fields=${formFields.map((f) => f.label).join('/')}`)
  const stateOf = (name) => (materials.find((m) => m.name === name) || {}).state
  check('审批页展示学生提交的材料信息',
    stateOf('国家助学金申请表') === 'DECLARED' && stateOf('家庭经济困难认定表') === 'AUTO_COLLECTED'
      && stateOf('身份证复印件') === 'DECLARED',
    JSON.stringify(materials.map((m) => `${m.name}:${m.state}`)))
  const evidenceRow = materials.find((m) => m.materialId === evidenceMaterialId)
  check('审批页材料展示已上传的佐证附件',
    !!evidenceRow && evidenceRow.needUpload === true
      && (evidenceRow.attachments || []).length === 1
      && evidenceRow.attachments[0].fileName === '低保证明.pdf'
      && evidenceRow.state === 'DECLARED',
    JSON.stringify(evidenceRow ? { name: evidenceRow.name, state: evidenceRow.state, attachments: evidenceRow.attachments } : null))
  const dlRes = await fetch(`${BASE}/biz/material-attachments/${evidenceAttachmentId}/download`, {
    headers: { Authorization: `Bearer ${tokens.zheng}` }
  })
  const dlText = await dlRes.text()
  check('辅导员可下载学生上传的佐证材料',
    dlRes.status === 200 && dlText === 'PDF-EVIDENCE-CONTENT' && String(dlRes.headers.get('content-disposition') || '').includes('filename'),
    `status=${dlRes.status} bytes=${dlText.length}`)
  const outsiderDownload = await api(`/biz/material-attachments/${evidenceAttachmentId}/download`, { token: tokens.li })
  check('无关教师不能下载未到其节点的佐证材料', outsiderDownload.json?.code === 40300, outsiderDownload.json?.message)
  const deleteBound = await api(`/biz/material-attachments/${evidenceAttachmentId}`, { token: tokens.wang, method: 'DELETE' })
  check('已随办件提交的佐证材料不可删除', deleteBound.json?.code !== 0, deleteBound.json?.message)
  const actionCodes = (subDetail?.data?.allowedActions || []).map((a) => a.code)
  check('审批页已取消转交动作（仅同意/驳回）',
    actionCodes.includes(1) && actionCodes.includes(2) && !actionCodes.includes(3), JSON.stringify(actionCodes))
  const transferResp = await api(`/biz/applications/${grantAppId}/transfer`, { token: tokens.zheng, method: 'POST' })
  check('转交接口已下线', transferResp.json?.code !== 0, `status=${transferResp.status} code=${transferResp.json?.code}`)

  // 线下纸质材料标注与辅导员确认
  const paperMats = materials.filter((m) => m.offlinePaper)
  const paperNames = paperMats.map((m) => m.name).sort()
  check('线下纸质材料已标注', JSON.stringify(paperNames) === JSON.stringify(['国家助学金申请表', '身份证复印件'].sort())
    && materials.every((m) => m.confirmStatus === 0),
    JSON.stringify(materials.map((m) => `${m.name}:offline=${m.offlinePaper},confirm=${m.confirmStatus}`)))

  const beforeBlock = await approve(tokens.zheng, grantAppId, '尚未确认纸质材料')
  check('未确认纸质材料前同意被拦截', beforeBlock.json?.code !== 0
    && String(beforeBlock.json?.message).includes('纸质材料') && String(beforeBlock.json?.message).includes('身份证复印件'),
    beforeBlock.json?.message)

  const outsiderConfirm = await api(
    `/biz/applications/${grantAppId}/materials/${paperMats[0].materialId}/confirm?status=1`,
    { token: tokens.li, method: 'POST' })
  check('非辅导员/非当前审批人不能确认纸质材料', outsiderConfirm.json?.code === 40300, outsiderConfirm.json?.message)

  for (const mat of paperMats) {
    const { json: confirmed } = await api(
      `/biz/applications/${grantAppId}/materials/${mat.materialId}/confirm?status=1`,
      { token: tokens.zheng, method: 'POST' })
    check(`辅导员确认已提交《${mat.name}》`, confirmed?.code === 0 && confirmed?.data?.status === 1, confirmed?.data?.message)
  }
  const { json: afterConfirm } = await api(`/biz/applications/${grantAppId}`, { token: tokens.zheng })
  const confirmedRows = (afterConfirm?.data?.materials || []).filter((m) => m.offlinePaper)
  check('审批页回显纸质材料确认结果', confirmedRows.length === 2
    && confirmedRows.every((m) => m.confirmStatus === 1 && m.confirmStatusText === '已确认提交'
      && String(m.confirmedBy || '').includes('郑老师')),
    JSON.stringify(confirmedRows.map((m) => `${m.name}:${m.confirmStatusText}/${m.confirmedBy}`)))

  // step1 学生提交申请（未配承办部门 → 辅导员郑老师）
  check('S1 待办仅出现于辅导员郑老师', (await pendingHas(tokens.zheng, grantAppId))
    && !(await pendingHas(tokens.li, grantAppId)) && !(await pendingHas(tokens.zhou, grantAppId)) && !(await pendingHas(tokens.wu, grantAppId)))
  const r1 = await approve(tokens.li, grantAppId, '学院越权审批')
  check('S1 非当前节点审批人被拒绝（李老师）', r1.json?.code !== 0, r1.json?.message)
  const ok1 = await approve(tokens.zheng, grantAppId, '辅导员已核实，同意提交')
  check('S1 郑老师同意 → 第2步 学院初审', ok1.json?.code === 0 && ok1.json?.data?.currentStepNo === 2 && ok1.json?.data?.status === 2,
    ok1.json?.data?.message)

  // 学生视角：学院初审节点（承办部门与学生同属 org1）不得出现同意/驳回
  const { json: stuDetail } = await api(`/biz/applications/${grantAppId}`, { token: tokens.wang })
  const stuCodes = (stuDetail?.data?.allowedActions || []).map((a) => a.code)
  check('学生在学院初审节点仍看不到同意/驳回', stuDetail?.code === 0 && !stuCodes.includes(1) && !stuCodes.includes(2),
    JSON.stringify(stuCodes))

  // 动态时间线：已审批节点带审批人姓名，当前节点带处理教师姓名
  const { json: tl2 } = await api(`/biz/applications/${grantAppId}/timeline`, { token: tokens.wang })
  const tl2Events = tl2?.data?.events || []
  const tl2Approve = tl2Events.filter((e) => e.type === 'APPROVE').pop()
  const tl2Current = tl2Events.find((e) => e.type === 'CURRENT')
  check('时间线已审批节点显示教师姓名', !!tl2Approve && String(tl2Approve.description).includes('审批人：郑老师（辅导员）'),
    tl2Approve?.description)
  check('时间线当前节点显示待处理教师姓名', !!tl2Current && String(tl2Current.description).includes('李老师（学院初审）'),
    tl2Current?.description)

  // step2 学院初审（org1 → 李老师）
  check('S2 待办转至学院初审李老师', (await pendingHas(tokens.li, grantAppId))
    && !(await pendingHas(tokens.zheng, grantAppId)) && !(await pendingHas(tokens.zhou, grantAppId)))
  const z2 = await approve(tokens.zheng, grantAppId, '辅导员越权')
  const c2 = await approve(tokens.zhou, grantAppId, '学生工作处越权')
  check('S2 辅导员与其他部门审批被拒绝', z2.json?.code !== 0 && c2.json?.code !== 0,
    `zheng=${z2.json?.code}/${z2.json?.message} zhou=${c2.json?.code}`)
  const ok2 = await approve(tokens.li, grantAppId, '学院初审通过')
  check('S2 李老师同意 → 第3步 学校复审', ok2.json?.code === 0 && ok2.json?.data?.currentStepNo === 3, ok2.json?.data?.message)

  // 办件流转到后续节点后，已审批过的教师仍可查看进度，且“我已审批”可回看
  const { json: liAfter2 } = await api(`/biz/applications/${grantAppId}/timeline`, { token: tokens.li })
  check('李老师通过后办件流转仍可查看进度（无“无权查看”）',
    liAfter2?.code === 0 && (liAfter2?.data?.events || []).some((e) => e.type === 'APPROVE'),
    `code=${liAfter2?.code} message=${liAfter2?.message || ''}`)
  const { json: liHandled2 } = await api('/biz/applications/handled?page=1&size=50', { token: tokens.li })
  const liHandledRow = (liHandled2?.data?.records || []).find((r) => r.applicationId === grantAppId)
  check('李老师“我已审批”包含刚通过的办件（本人审批状态=已通过，与整体审核中无关）',
    liHandled2?.code === 0 && !!liHandledRow && liHandledRow.myAction === 1 && liHandledRow.myStatusText === '已通过'
      && liHandledRow.statusText === '审核中' && liHandledRow.applicantName === '王小明',
    `row=${liHandledRow ? liHandledRow.myStatusText + '/overall=' + liHandledRow.statusText : 'none'}`)
  const { json: liHandledAction1 } = await api('/biz/applications/handled?action=1&page=1&size=50', { token: tokens.li })
  check('李老师“我已审批-已通过”按本人审批动作筛出该办件（办件整体仍审核中）',
    liHandledAction1?.code === 0 && (liHandledAction1?.data?.records || []).some((r) => r.applicationId === grantAppId))
  const { json: liHandledAction2 } = await api('/biz/applications/handled?action=2&page=1&size=50', { token: tokens.li })
  check('李老师“我已审批-已驳回”不含该办件',
    liHandledAction2?.code === 0 && !(liHandledAction2?.data?.records || []).some((r) => r.applicationId === grantAppId))

  const { json: tl3 } = await api(`/biz/applications/${grantAppId}/timeline`, { token: tokens.wang })
  const tl3Events = tl3?.data?.events || []
  const tl3LastApprove = tl3Events.filter((e) => e.type === 'APPROVE').pop()
  const tl3Current = tl3Events.find((e) => e.type === 'CURRENT')
  check('时间线显示学院初审审批人与学校复审当前处理人',
    !!tl3LastApprove && String(tl3LastApprove.description).includes('审批人：李老师（学院初审）')
      && !!tl3Current && String(tl3Current.description).includes('周老师（学校复审）'),
    `${tl3LastApprove?.description} | ${tl3Current?.description}`)

  // step3 学校复审（org2 → 周老师）
  check('S3 待办转至学校复审周老师', (await pendingHas(tokens.zhou, grantAppId)) && !(await pendingHas(tokens.li, grantAppId)))
  const l3 = await approve(tokens.li, grantAppId, '学院越权')
  check('S3 上一步审批人李老师被拒绝', l3.json?.code !== 0, l3.json?.message)
  const ok3 = await approve(tokens.zhou, grantAppId, '学校复审通过')
  check('S3 周老师同意 → 第4步 结果公示', ok3.json?.code === 0 && ok3.json?.data?.currentStepNo === 4, ok3.json?.data?.message)

  // step4 结果公示（org2 → 周老师）
  const ok4 = await approve(tokens.zhou, grantAppId, '公示无异议')
  check('S4 周老师同意 → 第5步 资助发放', ok4.json?.code === 0 && ok4.json?.data?.currentStepNo === 5, ok4.json?.data?.message)

  // step5 资助发放（org3 → 吴老师）
  check('S5 待办转至资助发放吴老师', (await pendingHas(tokens.wu, grantAppId)) && !(await pendingHas(tokens.zhou, grantAppId)))
  const z5 = await approve(tokens.zhou, grantAppId, '学生工作处越权')
  check('S5 周老师无法审批资助发放节点', z5.json?.code !== 0, z5.json?.message)
  const ok5 = await approve(tokens.wu, grantAppId, '资助金已发放')
  check('S5 吴老师同意 → 已通过（终审）', ok5.json?.code === 0 && ok5.json?.data?.status === 3 && ok5.json?.data?.currentStepNo === 5,
    ok5.json?.data?.message)

  // 终审通过后：历史审批人“我已审批-已通过”含该办件，时间线仍可查看
  const { json: liHandled3 } = await api('/biz/applications/handled?action=1&page=1&size=50', { token: tokens.li })
  check('李老师“我已审批-已通过”包含该已通过办件',
    liHandled3?.code === 0 && (liHandled3?.data?.records || []).some((r) => r.applicationId === grantAppId && r.myAction === 1),
    `total=${liHandled3?.data?.total}`)
  const { json: liHandled2After } = await api('/biz/applications/handled?action=2&page=1&size=50', { token: tokens.li })
  check('李老师“我已审批-已驳回”仍不含该办件',
    liHandled2After?.code === 0 && !(liHandled2After?.data?.records || []).some((r) => r.applicationId === grantAppId))
  const { json: liTimelineFinal } = await api(`/biz/applications/${grantAppId}/timeline`, { token: tokens.li })
  check('办件办结后李老师仍可查看进度时间线',
    liTimelineFinal?.code === 0 && (liTimelineFinal?.data?.events || []).length >= 6,
    `code=${liTimelineFinal?.code} events=${(liTimelineFinal?.data?.events || []).length}`)
  const { json: zhengHandled3 } = await api('/biz/applications/handled?action=1&page=1&size=50', { token: tokens.zheng })
  check('辅导员郑老师“我已审批-已通过”包含该办件',
    zhengHandled3?.code === 0 && (zhengHandled3?.data?.records || []).some((r) => r.applicationId === grantAppId && r.myAction === 1))
  const { json: wuHandled3 } = await api('/biz/applications/handled?action=1&page=1&size=50', { token: tokens.wu })
  check('吴老师“我已审批-已通过”包含该办件',
    wuHandled3?.code === 0 && (wuHandled3?.data?.records || []).some((r) => r.applicationId === grantAppId && r.myAction === 1))

  const { json: detail } = await api(`/biz/applications/${grantAppId}`, { token: tokens.wang })
  check('审批记录完整（5 条同意）', detail?.code === 0 && (detail?.data?.records || []).length === 5
    && (detail?.data?.records || []).every((r) => r.action === 1),
    `records=${(detail?.data?.records || []).length} status=${detail?.data?.statusText}`)
}

// ---------- 3. 请假三阶段流转 ----------
{
  const leaveValues = {
    name: '王小明', studentNo: '2025520538', grade: '2023', college: '计算机科学与工程学院',
    enrollmentStatus: '在读', difficultyLevel: '困难',
    leaveType: '病假', startDate: '2026-12-20', endDate: '2026-12-22',
    reason: '感冒发热，需要休息治疗三天', emergencyPhone: '13800004444'
  }
  const { json } = await api('/biz/items/2/applications', {
    token: tokens.wang, method: 'POST', body: { values: leaveValues, providedMaterials: ['请假条'] }
  })
  const leaveAppId = json?.data?.applicationId
  if (leaveAppId) createdAppIds.push(leaveAppId)
  check('王小明提交请假申请', json?.code === 0 && json?.data?.currentStepNo === 1, `appNo=${json?.data?.appNo}`)

  // 若当前配置存在必需线下纸质材料：辅导员确认后才可同意（按实际配置动态适配）
  const { json: leaveDetail } = await api(`/biz/applications/${leaveAppId}`, { token: tokens.zheng })
  const leavePaper = (leaveDetail?.data?.materials || []).find((m) => m.required && m.offlinePaper && m.confirmStatus === 0)
  if (leavePaper) {
    check(`必需纸质材料标注线下提交（${leavePaper.name}）`, leavePaper.offlinePaper === true,
      JSON.stringify((leaveDetail?.data?.materials || []).map((m) => `${m.name}:offline=${m.offlinePaper}`)))
    const leaveBlocked = await approve(tokens.zheng, leaveAppId, '未确认纸质材料')
    check('未确认纸质材料前同意被拦截', leaveBlocked.json?.code !== 0 && String(leaveBlocked.json?.message).includes('纸质材料'),
      leaveBlocked.json?.message)
    const { json: leaveConfirmed } = await api(
      `/biz/applications/${leaveAppId}/materials/${leavePaper.materialId}/confirm?status=1`,
      { token: tokens.zheng, method: 'POST' })
    check(`辅导员确认已收到纸质《${leavePaper.name}》`, leaveConfirmed?.code === 0 && leaveConfirmed?.data?.status === 1, leaveConfirmed?.data?.message)
  }

  const { json: leaveProgress } = await api(`/biz/applications/${leaveAppId}`, { token: tokens.wang })
  const leaveTotalSteps = (leaveProgress?.data?.steps || []).length
  const ok1 = await approve(tokens.zheng, leaveAppId, '同意提交')
  check('L1 郑老师同意 → 第2步 辅导员审批', ok1.json?.code === 0 && ok1.json?.data?.currentStepNo === 2, ok1.json?.data?.message)
  const l2 = await approve(tokens.li, leaveAppId, '非辅导员越权')
  check('L2 李老师不是该生辅导员，审批被拒绝', l2.json?.code !== 0, l2.json?.message)
  const ok2 = await approve(tokens.zheng, leaveAppId, '辅导员批准病假')
  if (leaveTotalSteps >= 3) {
    check('L2 郑老师同意 → 第3步 学院备案', ok2.json?.code === 0 && ok2.json?.data?.currentStepNo === 3, ok2.json?.data?.message)
    check('L3 待办转至学院备案李老师', (await pendingHas(tokens.li, leaveAppId)) && !(await pendingHas(tokens.zheng, leaveAppId)))
    const z3 = await approve(tokens.zheng, leaveAppId, '辅导员越权备案')
    check('L3 郑老师无法审批学院备案节点', z3.json?.code !== 0, z3.json?.message)
    const ok3 = await approve(tokens.li, leaveAppId, '学院已备案')
    check('L3 李老师同意 → 已通过', ok3.json?.code === 0 && ok3.json?.data?.status === 3, ok3.json?.data?.message)
  } else {
    check('L2 郑老师同意 → 已通过（末节点）', ok2.json?.code === 0 && ok2.json?.data?.status === 3, ok2.json?.data?.message)
    const { json: leaveTimeline } = await api(`/biz/applications/${leaveAppId}/timeline`, { token: tokens.zheng })
    check('L2 辅导员办结后仍可查看请假办件时间线', leaveTimeline?.code === 0, `code=${leaveTimeline?.code}`)
  }
}

// ---------- 3.1 驳回场景：教师个人审批状态只取决于本人动作 ----------
{
  const leaveValues = {
    name: '王小明', studentNo: '2025520538', grade: '2023', college: '计算机科学与工程学院',
    enrollmentStatus: '在读', difficultyLevel: '困难',
    leaveType: '事假', startDate: '2026-12-23', endDate: '2026-12-24',
    reason: '临时办件：验证教师个人审批状态', emergencyPhone: '13800004444'
  }
  const { json: sub } = await api('/biz/items/2/applications', {
    token: tokens.wang, method: 'POST', body: { values: leaveValues, providedMaterials: ['请假条'] }
  })
  const rejectAppId = sub?.data?.applicationId
  if (rejectAppId) createdAppIds.push(rejectAppId)
  const rej = await api(`/biz/applications/${rejectAppId}/reject?remark=${encodeURIComponent('材料不完整，请补充')}`, {
    token: tokens.zheng, method: 'POST'
  })
  check('R1 郑老师驳回办件', rej.json?.code === 0 && rej.json?.data?.status === 4, rej.json?.data?.message)
  const { json: zhengRejected } = await api('/biz/applications/handled?action=2&page=1&size=50', { token: tokens.zheng })
  const rejectedRow = (zhengRejected?.data?.records || []).find((r) => r.applicationId === rejectAppId)
  check('郑老师“我已审批-已驳回”包含该办件（本人审批状态=已驳回）',
    zhengRejected?.code === 0 && !!rejectedRow && rejectedRow.myAction === 2 && rejectedRow.myStatusText === '已驳回',
    `row=${rejectedRow ? rejectedRow.myStatusText + '/overall=' + rejectedRow.statusText : 'none'}`)
  const { json: zhengPassed } = await api('/biz/applications/handled?action=1&page=1&size=50', { token: tokens.zheng })
  check('郑老师“我已审批-已通过”不含被本人驳回的办件',
    zhengPassed?.code === 0 && !(zhengPassed?.data?.records || []).some((r) => r.applicationId === rejectAppId))
  const { json: zhengRejectTimeline } = await api(`/biz/applications/${rejectAppId}/timeline`, { token: tokens.zheng })
  check('驳回后郑老师仍可查看该办件时间线', zhengRejectTimeline?.code === 0)
}

// ---------- 4. 清理测试办件（保留账号与阶段配置） ----------
if (createdAppIds.length) {
  const ids = createdAppIds.filter(Boolean).join(',')
  try {
    let storagePaths = ''
    if (createdAttachmentIds.length) {
      try {
        storagePaths = execFileSync(MYSQL, ['-uroot', '-p123456', '--default-character-set=utf8mb4', '-N', '-B', 'ca', '-e',
          `SELECT storage_path FROM sys_attachment WHERE id IN (${createdAttachmentIds.join(',')});`],
          { encoding: 'utf8' })
      } catch { storagePaths = '' }
    }
    const attachmentCleanup = createdAttachmentIds.length
      ? `DELETE FROM sys_attachment WHERE id IN (${createdAttachmentIds.join(',')});`
      : ''
    execFileSync(MYSQL, ['-uroot', '-p123456', '--default-character-set=utf8mb4', 'ca', '-e',
      `DELETE FROM biz_reminder WHERE application_id IN (${ids}); DELETE FROM biz_approval_record WHERE application_id IN (${ids}); DELETE FROM biz_application_material WHERE application_id IN (${ids}); ${attachmentCleanup} DELETE FROM biz_application WHERE id IN (${ids});`],
      { stdio: 'ignore' })
    storagePaths.split(/\r?\n/).map((line) => line.trim()).filter((line) => line.startsWith('local://')).forEach((path) => {
      const file = resolve('data/objects', path.substring('local://'.length))
      if (existsSync(file)) {
        try { unlinkSync(file) } catch { /* 忽略测试文件清理失败 */ }
      }
    })
  } catch (e) {
    console.log('cleanup warn:', e.message)
  }
}

const failed = results.filter((r) => !r.ok)
console.log(`\nSUMMARY: ${results.length - failed.length}/${results.length} passed`)
console.log(`CLEANUP_IDS: ${createdAppIds.join(',')}`)
process.exit(failed.length ? 1 : 0)
