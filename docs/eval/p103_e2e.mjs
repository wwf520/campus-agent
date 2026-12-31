import { readFileSync } from 'node:fs'

const BASE = 'http://localhost:8083/api/v1'
const results = []

function check(name, ok, detail) {
  results.push({ name, ok, detail })
  console.log(`${ok ? 'PASS' : 'FAIL'} | ${name} | ${detail}`)
}

async function login(username, password) {
  const response = await fetch(`${BASE}/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password })
  })
  const json = await response.json()
  return json.data.token
}

async function preview(token, filePath, filename) {
  const form = new FormData()
  form.append('file', new Blob([readFileSync(filePath)]), filename)
  const response = await fetch(`${BASE}/kb/preview`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}` },
    body: form
  })
  return response.json()
}

const admin = await login('ADMIN001', 'Admin@2026')
const root = 'C:/Users/Reven/Desktop/AiWork/CampusAgent'

const cases = [
  { name: 'HTML', path: `${root}/docs/samples/policy_sample.html`, file: 'policy_sample.html', expectClauses: 5 },
  { name: 'Word(docx)', path: `${root}/docs/samples/policy_sample.docx`, file: 'policy_sample.docx', expectClauses: 5 },
  { name: 'TXT', path: `${root}/docs/samples/国家助学金评审办法_样例.txt`, file: 'policy_sample.txt', expectClauses: 1 },
  { name: 'PDF(导出样例)', path: `${root}/docs/exports/国家助学金申请_申请表.pdf`, file: 'form_sample.pdf', expectClauses: 0 }
]

for (const item of cases) {
  const json = await preview(admin, item.path, item.file)
  const data = json.data
  const okBase = json.code === 0 && data && data.textLength > 20 && data.chunks.length >= 1
  const clauseNos = (data?.chunks || []).map(c => c.clauseNo).filter(Boolean)
  console.log(`  ${item.name}: code=${json.code} textLen=${data?.textLength} chunks=${data?.chunks?.length} clauses=${JSON.stringify(clauseNos)}`)
  check(`${item.name} 解析预览`, okBase,
    `textLen=${data?.textLength} chunks=${data?.chunks?.length} 条款=${clauseNos.length}`)
  if (item.expectClauses > 0) {
    check(`${item.name} 条款切分`, clauseNos.length >= Math.min(item.expectClauses, 3),
      clauseNos.join(','))
  }
}

// 不支持格式拒绝
{
  const { writeFileSync } = await import('node:fs')
  const badPath = `${root}/docs/samples/policy_sample.exe`
  writeFileSync(badPath, 'not a policy file')
  const form = new FormData()
  form.append('file', new Blob([readFileSync(badPath)]), 'policy_sample.exe')
  const response = await fetch(`${BASE}/kb/preview`, {
    method: 'POST', headers: { Authorization: `Bearer ${admin}` }, body: form
  })
  const json = await response.json()
  check('不支持格式拦截', json.code === 40000, `${json.code} ${json.message}`)
}

const failed = results.filter(r => !r.ok)
console.log(`\n==== ${results.length - failed.length}/${results.length} PASS ====`)
if (failed.length) {
  console.log('FAILED:', JSON.stringify(failed, null, 2))
  process.exit(1)
}
