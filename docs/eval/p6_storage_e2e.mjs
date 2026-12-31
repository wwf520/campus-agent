// P6-01/对象存储：政策文件入库 → 原文存入对象存储（未启用 MinIO 时降级 local://）
import { readFileSync } from 'node:fs'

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
    method, headers, body: body ? JSON.stringify(body) : undefined
  })
  const text = await response.text()
  let json = null
  try { json = JSON.parse(text) } catch { json = { raw: text } }
  return { status: response.status, json }
}

const login = await api('/auth/login', {
  method: 'POST',
  body: { username: 'ADMIN001', password: 'Admin@2026' }
})
const admin = login.json.data.token

// 上传勤工助学政策（HTML）入库
const form = new FormData()
form.append('file', new Blob([readFileSync('C:/Users/Reven/Desktop/AiWork/CampusAgent/docs/samples/policy_sample.html')]), 'policy_sample.html')
const params = new URLSearchParams({
  title: '明德大学学生勤工助学管理办法',
  docNo: '校学字〔2026〕22号',
  category: '勤工助学',
  academicYear: '2025-2026',
  educationLevel: '本科',
  version: 'V1.0'
})
const response = await fetch(`${BASE}/kb/documents/ingest?${params}`, {
  method: 'POST',
  headers: { Authorization: `Bearer ${admin}` },
  body: form
})
const json = await response.json()
check('政策文件入库', json.code === 0 && json.data?.documentId > 0,
  `docId=${json.data?.documentId} chunks=${json.data?.chunkCount}`)

// 校验 file_url 已写入对象存储路径（local:// 降级）
const list = await api('/kb/documents?keyword=' + encodeURIComponent('勤工助学') + '&page=1&size=5', { token: admin })
const doc = list.json.data.records[0]
check('文档记录含对象存储路径', !!doc && (doc.fileUrl.startsWith('local://kb/') || doc.fileUrl.startsWith('minio://')),
  `fileUrl=${doc?.fileUrl}`)
check('文档待审核状态（不入检索）', doc.status === 0, `status=${doc.status}`)
check('文件类型与条款数', doc.fileType === 'html' && doc.chunkCount >= 5,
  `type=${doc.fileType} chunks=${doc.chunkCount}`)

const failed = results.filter(r => !r.ok)
console.log(`\n==== ${results.length - failed.length}/${results.length} PASS ====`)
if (failed.length) {
  console.log('FAILED:', JSON.stringify(failed, null, 2))
  process.exit(1)
}
