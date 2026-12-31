<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type UploadFile } from 'element-plus'
import {
  approveDocument,
  fetchDocuments,
  hybridSearch,
  ingestDocument,
  offlineDocument,
  previewDocument,
  type HybridRetrievalResult,
  type KbDocumentRow,
  type KbPreviewResult
} from '@/api/kb'

const activeTab = ref<'documents' | 'search'>('documents')

const documents = ref<KbDocumentRow[]>([])
const total = ref(0)
const tableLoading = ref(false)
const page = reactive({
  current: 1,
  size: 10,
  keyword: '',
  status: '' as '' | '0' | '1'
})

const upload = reactive({
  file: null as File | null,
  title: '',
  docNo: '',
  category: '助学金',
  academicYear: '2025-2026',
  educationLevel: '本科',
  college: '',
  applicableObject: '',
  effectiveDate: '',
  version: 'V1.0'
})
const uploadRef = ref()
const preview = ref<KbPreviewResult | null>(null)
const previewing = ref(false)
const ingesting = ref(false)

const searchForm = reactive({
  query: '助学金申请条件',
  topK: 5,
  academicYear: '',
  educationLevel: '',
  college: '',
  applicableObject: ''
})
const searching = ref(false)
const searchResult = ref<HybridRetrievalResult | null>(null)

async function loadDocuments() {
  tableLoading.value = true
  try {
    const response = await fetchDocuments({
      page: page.current,
      size: page.size,
      keyword: page.keyword || undefined,
      status: page.status === '' ? undefined : Number(page.status)
    })
    documents.value = response.data.data.records
    total.value = response.data.data.total
  } finally {
    tableLoading.value = false
  }
}

function handleFileChange(file: UploadFile) {
  upload.file = (file.raw as File) ?? null
  preview.value = null
  if (!upload.title && file.name) {
    upload.title = file.name.replace(/\.[^.]+$/, '')
  }
}

function handleFileRemove() {
  upload.file = null
  preview.value = null
}

async function handlePreview() {
  if (!upload.file) {
    ElMessage.warning('请先选择政策文件')
    return
  }
  previewing.value = true
  try {
    const response = await previewDocument(upload.file)
    preview.value = response.data.data
  } finally {
    previewing.value = false
  }
}

async function handleIngest() {
  if (!upload.file) {
    ElMessage.warning('请先选择政策文件')
    return
  }
  if (!upload.title.trim()) {
    ElMessage.warning('请填写文件标题')
    return
  }
  ingesting.value = true
  try {
    const response = await ingestDocument(upload.file, {
      title: upload.title.trim(),
      docNo: upload.docNo,
      category: upload.category,
      academicYear: upload.academicYear,
      educationLevel: upload.educationLevel,
      college: upload.college,
      applicableObject: upload.applicableObject,
      effectiveDate: upload.effectiveDate,
      version: upload.version
    })
    const result = response.data.data
    ElMessage.success(
      `入库完成：${result.chunkCount} 条款，向量 ${result.vectorSuccess}/${result.chunkCount}，ES ${result.esSuccess}/${result.chunkCount}`
    )
    uploadRef.value?.clearFiles()
    upload.file = null
    upload.title = ''
    upload.docNo = ''
    preview.value = null
    page.current = 1
    await loadDocuments()
  } finally {
    ingesting.value = false
  }
}

async function handleApprove(row: KbDocumentRow) {
  await ElMessageBox.confirm(
    `确认审核生效《${row.title}》？同文号的旧版本将自动失效并从检索库隔离。`,
    '审核生效',
    { confirmButtonText: '生效', cancelButtonText: '取消', type: 'warning' }
  )
  const response = await approveDocument(row.id)
  const result = response.data.data
  const offlined = result.offlinedDocumentIds.length
    ? `，旧版本 #${result.offlinedDocumentIds.join('、')} 已失效`
    : ''
  ElMessage.success(`已生效，${result.chunkCount} 条款可被检索${offlined}`)
  await loadDocuments()
}

async function handleOffline(row: KbDocumentRow) {
  await ElMessageBox.confirm(
    `确认将《${row.title}》置为失效？其条款将从向量库与 ES 索引中删除。`,
    '文档失效',
    { confirmButtonText: '失效', cancelButtonText: '取消', type: 'warning' }
  )
  await offlineDocument(row.id)
  ElMessage.success('已失效并从检索库隔离')
  await loadDocuments()
}

async function handleSearch() {
  if (!searchForm.query.trim()) {
    ElMessage.warning('请输入检索问题')
    return
  }
  searching.value = true
  try {
    const response = await hybridSearch({
      query: searchForm.query.trim(),
      topK: searchForm.topK,
      academicYear: searchForm.academicYear || undefined,
      educationLevel: searchForm.educationLevel || undefined,
      college: searchForm.college || undefined,
      applicableObject: searchForm.applicableObject || undefined
    })
    searchResult.value = response.data.data
  } finally {
    searching.value = false
  }
}

function statusText(row: KbDocumentRow) {
  if (row.status === 1) return '生效中'
  return row.publishedAt ? '已失效' : '待审核'
}

function statusType(row: KbDocumentRow): 'success' | 'info' | 'warning' {
  if (row.status === 1) return 'success'
  return row.publishedAt ? 'info' : 'warning'
}

onMounted(loadDocuments)
</script>

<template>
  <section>
<el-tabs v-model="activeTab" class="kb-tabs">
      <el-tab-pane label="文档管理" name="documents">
        <div class="kb-grid">
          <div class="card kb-card">
            <h2>上传政策文件</h2>
            <p class="kb-hint">支持 PDF / Word / HTML / TXT / Markdown，单文件 ≤ 20MB。上传后为“待审核”，审核生效后才可被检索。</p>

            <el-upload
              ref="uploadRef"
              drag
              :auto-upload="false"
              :limit="1"
              accept=".pdf,.doc,.docx,.html,.htm,.txt,.md"
              :on-change="handleFileChange"
              :on-remove="handleFileRemove"
            >
              <div class="upload-hint">
                <div class="upload-plus">＋</div>
                <div>拖拽文件到此处，或点击选择</div>
              </div>
            </el-upload>

            <div class="form-grid">
              <div>
                <label class="field-label">文件标题 *</label>
                <el-input v-model="upload.title" placeholder="如：国家助学金评审办法（2026 修订）" />
              </div>
              <div>
                <label class="field-label">发文字号</label>
                <el-input v-model="upload.docNo" placeholder="如：明德学〔2026〕12 号" />
              </div>
              <div>
                <label class="field-label">政策分类</label>
                <el-select v-model="upload.category" style="width: 100%">
                  <el-option v-for="item in ['奖学金', '助学金', '助学贷款', '请假', '学籍', '毕业']" :key="item" :label="item" :value="item" />
                </el-select>
              </div>
              <div>
                <label class="field-label">适用学年</label>
                <el-input v-model="upload.academicYear" placeholder="如：2025-2026" />
              </div>
              <div>
                <label class="field-label">培养层次</label>
                <el-select v-model="upload.educationLevel" style="width: 100%" clearable>
                  <el-option v-for="item in ['专科', '本科', '研究生']" :key="item" :label="item" :value="item" />
                </el-select>
              </div>
              <div>
                <label class="field-label">适用学院</label>
                <el-input v-model="upload.college" placeholder="留空表示全校" />
              </div>
              <div>
                <label class="field-label">适用对象</label>
                <el-input v-model="upload.applicableObject" placeholder="如：全日制本专科在校学生" />
              </div>
              <div>
                <label class="field-label">生效日期</label>
                <el-date-picker v-model="upload.effectiveDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
              </div>
              <div>
                <label class="field-label">版本号</label>
                <el-input v-model="upload.version" placeholder="V1.0" />
              </div>
            </div>

            <div class="kb-actions">
              <el-button :loading="previewing" @click="handlePreview">解析预览</el-button>
              <el-button type="primary" :loading="ingesting" @click="handleIngest">入库</el-button>
            </div>

            <div v-if="preview" class="preview-box">
              <div class="preview-meta">
                {{ preview.fileName }} · {{ preview.charCount }} 字 · 切分 {{ preview.chunkCount }} 条款
              </div>
              <ol class="preview-list">
                <li v-for="(chunk, index) in preview.chunks.slice(0, 5)" :key="index">
                  <strong>{{ chunk.clauseNo || '前言' }}</strong>
                  <span>{{ chunk.title || (chunk.content || '').slice(0, 40) }}</span>
                </li>
              </ol>
            </div>
          </div>

          <div class="card kb-card">
            <div class="list-head">
              <h2>文档列表</h2>
              <div class="list-filters">
                <el-input v-model="page.keyword" placeholder="标题 / 文号" clearable style="width: 160px" @keyup.enter="loadDocuments" />
                <el-select v-model="page.status" style="width: 110px" @change="loadDocuments">
                  <el-option label="全部状态" value="" />
                  <el-option label="生效中" value="1" />
                  <el-option label="未生效" value="0" />
                </el-select>
                <el-button @click="loadDocuments">查询</el-button>
              </div>
            </div>

            <el-table :data="documents" v-loading="tableLoading" style="width: 100%">
              <el-table-column prop="title" label="标题" min-width="180" show-overflow-tooltip />
              <el-table-column prop="docNo" label="文号" width="130" show-overflow-tooltip />
              <el-table-column prop="version" label="版本" width="70" />
              <el-table-column prop="chunkCount" label="条款" width="60" />
              <el-table-column label="状态" width="90">
                <template #default="{ row }">
                  <el-tag :type="statusType(row)" effect="light" round>{{ statusText(row) }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="150" fixed="right">
                <template #default="{ row }">
                  <el-button v-if="row.status !== 1" link type="primary" @click="handleApprove(row)">生效</el-button>
                  <el-button v-else link type="danger" @click="handleOffline(row)">失效</el-button>
                </template>
              </el-table-column>
            </el-table>

            <el-pagination
              v-model:current-page="page.current"
              :page-size="page.size"
              :total="total"
              layout="total, prev, pager, next"
              class="kb-pagination"
              @current-change="loadDocuments"
            />
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="检索测试" name="search">
        <div class="card kb-card">
          <h2>混合检索引擎测试台</h2>
          <p class="kb-hint">向量 Top20 + BM25 Top20 → RRF 融合 → gte-rerank 精排，支持按学年/层次/学院/适用对象预过滤。</p>

          <div class="search-bar">
            <el-input v-model="searchForm.query" placeholder="输入问题，如：助学金申请条件" @keyup.enter="handleSearch" />
            <el-input-number v-model="searchForm.topK" :min="1" :max="20" />
            <el-button type="primary" :loading="searching" @click="handleSearch">检索</el-button>
          </div>

          <div class="filter-row">
            <el-input v-model="searchForm.academicYear" placeholder="学年（如 2025-2026）" clearable />
            <el-select v-model="searchForm.educationLevel" placeholder="培养层次" clearable style="width: 160px">
              <el-option v-for="item in ['专科', '本科', '研究生']" :key="item" :label="item" :value="item" />
            </el-select>
            <el-input v-model="searchForm.college" placeholder="学院" clearable />
            <el-input v-model="searchForm.applicableObject" placeholder="适用对象" clearable />
          </div>

          <div v-if="searchResult" class="search-summary">
            <span class="pill pill--ok">向量召回 {{ searchResult.vectorHitCount }}</span>
            <span class="pill pill--accent">BM25 召回 {{ searchResult.bm25HitCount }}</span>
            <span class="pill">{{ searchResult.rerankApplied ? '已重排' : 'RRF 排序（未重排）' }}</span>
            <span class="pill">Top {{ searchResult.hits.length }}</span>
          </div>

          <div v-if="searchResult" class="hit-list">
            <article v-for="hit in searchResult.hits" :key="hit.chunkId" class="hit">
              <div class="hit-rank">{{ hit.rank }}</div>
              <div class="hit-body">
                <div class="hit-head">
                  <strong>{{ hit.clauseNo || '前言' }}</strong>
                  <span class="hit-title">{{ hit.title }}</span>
                  <span class="pill">v#{{ hit.vectorRank || '—' }} · b#{{ hit.bm25Rank || '—' }}</span>
                  <span v-if="hit.rerankScore != null" class="pill pill--ok">rerank {{ hit.rerankScore.toFixed(3) }}</span>
                </div>
                <p>{{ hit.content }}</p>
              </div>
            </article>
            <el-empty v-if="!searchResult.hits.length" description="无命中：可尝试放宽过滤条件" />
          </div>
        </div>
      </el-tab-pane>
    </el-tabs>
  </section>
</template>

<style scoped>
.kb-tabs {
  margin-top: 18px;
}

.kb-grid {
  display: grid;
  grid-template-columns: 1.1fr 1.4fr;
  gap: 16px;
}

@media (max-width: 1180px) {
  .kb-grid {
    grid-template-columns: 1fr;
  }
}

.kb-card {
  padding: 20px 22px;
}

.kb-card h2 {
  font-size: 16px;
  font-weight: 650;
  letter-spacing: -0.01em;
}

.kb-hint {
  margin-top: 6px;
  font-size: 12.5px;
  color: var(--text-2);
}

.form-grid {
  margin-top: 14px;
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px 14px;
}

.kb-actions {
  margin-top: 16px;
  display: flex;
  gap: 10px;
}

.preview-box {
  margin-top: 14px;
  border: 1px dashed var(--sep-strong);
  border-radius: 12px;
  padding: 12px 14px;
  background: var(--surface-2, rgba(0, 0, 0, 0.02));
}

.preview-meta {
  font-size: 12.5px;
  color: var(--text-2);
}

.preview-list {
  margin: 8px 0 0;
  padding-left: 18px;
  font-size: 12.5px;
  color: var(--text-2);
  display: grid;
  gap: 4px;
}

.preview-list strong {
  color: var(--text);
  margin-right: 6px;
}

.list-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.list-filters {
  display: flex;
  gap: 8px;
  align-items: center;
}

.kb-pagination {
  margin-top: 14px;
  justify-content: flex-end;
}

.search-bar {
  margin-top: 14px;
  display: flex;
  gap: 10px;
}

.search-bar .el-input {
  flex: 1;
}

.filter-row {
  margin-top: 10px;
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 10px;
}

@media (max-width: 860px) {
  .filter-row {
    grid-template-columns: 1fr 1fr;
  }
}

.search-summary {
  margin-top: 14px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.hit-list {
  margin-top: 12px;
  display: grid;
  gap: 10px;
}

.hit {
  display: flex;
  gap: 12px;
  padding: 12px 14px;
  border: 1px solid var(--sep);
  border-radius: 12px;
  background: var(--surface);
}

.hit-rank {
  flex: none;
  width: 26px;
  height: 26px;
  border-radius: 8px;
  display: grid;
  place-items: center;
  font-size: 12.5px;
  font-weight: 700;
  color: var(--accent);
  background: var(--accent-soft);
}

.hit-body {
  min-width: 0;
}

.hit-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}

.hit-title {
  color: var(--text-2);
}

.hit-body p {
  margin-top: 6px;
  font-size: 12.5px;
  line-height: 1.55;
  color: var(--text-2);
}

.upload-hint {
  font-size: 13px;
  color: var(--text-2);
}

.upload-plus {
  font-size: 26px;
  color: var(--text-3);
  line-height: 1;
  margin-bottom: 8px;
}
</style>
