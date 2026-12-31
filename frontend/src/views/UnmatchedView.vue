<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  fetchUnmatchedQuestions,
  fetchUnmatchedSummary,
  handleUnmatched,
  reopenUnmatched,
  type UnmatchedRow,
  type UnmatchedSummary
} from '@/api/unmatched'

const router = useRouter()
const rows = ref<UnmatchedRow[]>([])
const total = ref(0)
const loading = ref(false)
const summary = ref<UnmatchedSummary | null>(null)
const filters = reactive({
  status: 0 as number | null,
  keyword: '',
  page: 1,
  size: 8
})
const statusOptions: Array<{ label: string; value: number | null }> = [
  { label: '待处理', value: 0 },
  { label: '已处理', value: 1 },
  { label: '已忽略', value: 2 },
  { label: '全部', value: null }
]

const handleDialog = reactive({
  visible: false,
  saving: false,
  row: null as UnmatchedRow | null,
  status: 1,
  note: ''
})

async function load() {
  loading.value = true
  try {
    const [pageResponse, summaryResponse] = await Promise.all([
      fetchUnmatchedQuestions({
        status: filters.status ?? undefined,
        keyword: filters.keyword || undefined,
        page: filters.page,
        size: filters.size
      }),
      fetchUnmatchedSummary()
    ])
    rows.value = pageResponse.data.data.records
    total.value = pageResponse.data.data.total
    summary.value = summaryResponse.data.data
  } finally {
    loading.value = false
  }
}

function applyStatus(value: number | null) {
  filters.status = value
  filters.page = 1
  load()
}

function search() {
  filters.page = 1
  load()
}

function changePage(page: number) {
  filters.page = page
  load()
}

function fmt(value?: string | null) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

function reasonTone(reason: number) {
  if (reason === 1) return 'pill--accent'
  if (reason === 2) return 'pill--warn'
  return ''
}

function statusTone(status: number) {
  if (status === 1) return 'pill--ok'
  if (status === 2) return ''
  return 'pill--warn'
}

function openHandle(row: UnmatchedRow, status: number) {
  handleDialog.row = row
  handleDialog.status = status
  handleDialog.note = status === 1 ? '' : '暂不处理'
  handleDialog.visible = true
}

async function submitHandle() {
  if (!handleDialog.row) return
  handleDialog.saving = true
  try {
    await handleUnmatched(handleDialog.row.id, handleDialog.status, handleDialog.note)
    ElMessage.success(handleDialog.status === 1 ? '已标记为已处理' : '已忽略')
    handleDialog.visible = false
    await load()
  } finally {
    handleDialog.saving = false
  }
}

async function reopen(row: UnmatchedRow) {
  await reopenUnmatched(row.id)
  ElMessage.success('已重新打开')
  await load()
}

function goKnowledge() {
  router.push('/kb-admin')
}

onMounted(load)
</script>

<template>
  <section v-loading="loading">
<div v-if="summary" class="summary-grid">
      <div class="card summary-card">
        <span class="label">待处理</span>
        <strong>{{ summary.pending }}</strong>
      </div>
      <div class="card summary-card">
        <span class="label">已处理</span>
        <strong>{{ summary.handled }}</strong>
      </div>
      <div class="card summary-card">
        <span class="label">已忽略</span>
        <strong>{{ summary.ignored }}</strong>
      </div>
      <div class="card summary-card">
        <span class="label">累计未命中次数</span>
        <strong>{{ summary.totalOccur }}</strong>
      </div>
    </div>

    <div class="filter-bar">
      <div class="chips">
        <button
          v-for="option in statusOptions"
          :key="String(option.value)"
          type="button"
          class="chip"
          :class="{ 'is-on': filters.status === option.value }"
          @click="applyStatus(option.value)"
        >
          {{ option.label }}
        </button>
      </div>
      <el-input
        v-model="filters.keyword"
        class="search-input"
        placeholder="搜索问题关键词"
        clearable
        @keyup.enter="search"
        @clear="search"
      >
        <template #append>
          <el-button @click="search">搜索</el-button>
        </template>
      </el-input>
    </div>

    <el-table :data="rows" class="table-card">
      <el-table-column label="问题" min-width="240">
        <template #default="{ row }">
          <p class="question-text">{{ row.question }}</p>
          <p v-if="row.handleNote" class="note-text">处理说明：{{ row.handleNote }}（{{ row.handlerName || '—' }}）</p>
        </template>
      </el-table-column>
      <el-table-column label="原因" width="110">
        <template #default="{ row }">
          <span class="pill" :class="reasonTone(row.reason)">{{ row.reasonText }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="occurCount" label="频次" width="80" sortable />
      <el-table-column label="最近出现" width="150">
        <template #default="{ row }">{{ fmt(row.lastSeenAt) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <span class="pill" :class="statusTone(row.status)">{{ row.statusText }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="230" fixed="right">
        <template #default="{ row }">
          <template v-if="row.status === 0">
            <el-button link type="primary" size="small" @click="openHandle(row, 1)">已处理</el-button>
            <el-button link type="info" size="small" @click="openHandle(row, 2)">忽略</el-button>
          </template>
          <el-button v-else link type="primary" size="small" @click="reopen(row)">重新打开</el-button>
          <el-button link type="warning" size="small" @click="goKnowledge">去补充知识</el-button>
        </template>
      </el-table-column>
    </el-table>

    <p v-if="!rows.length && !loading" class="empty-text">当前筛选下暂无未命中问题</p>

    <div v-if="total > filters.size" class="pager">
      <el-pagination
        layout="prev, pager, next"
        :total="total"
        :page-size="filters.size"
        :current-page="filters.page"
        @current-change="changePage"
      />
    </div>

    <el-dialog
      v-model="handleDialog.visible"
      :title="handleDialog.status === 1 ? '标记已处理' : '忽略该问题'"
      width="480px"
    >
      <p class="dialog-question">{{ handleDialog.row?.question }}</p>
      <el-form label-width="80px">
        <el-form-item label="处理说明">
          <el-input
            v-model="handleDialog.note"
            type="textarea"
            :rows="3"
            :placeholder="handleDialog.status === 1 ? '如：已补充《助学金评审办法》并验证可检索' : '如：与业务无关的闲聊'"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="handleDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="handleDialog.saving" @click="submitHandle">确认</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.pill--warn {
  background: var(--warn-soft);
  color: var(--warn);
}

.summary-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 14px;
  margin-bottom: 16px;
}

.summary-card {
  padding: 16px 20px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.summary-card .label {
  font-size: 12.5px;
  color: var(--text-2);
  font-weight: 600;
}

.summary-card strong {
  font-size: 26px;
  font-weight: 700;
}

.filter-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}

.chips {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.chip {
  border: 1px solid var(--sep-strong);
  background: var(--surface);
  color: var(--text-2);
  border-radius: 980px;
  padding: 5px 14px;
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.15s ease;
}

.chip:hover {
  border-color: var(--accent);
  color: var(--accent);
}

.chip.is-on {
  background: var(--accent);
  border-color: var(--accent);
  color: #fff;
}

.search-input {
  max-width: 300px;
}

.table-card {
  background: var(--surface);
  border: 1px solid var(--sep);
  border-radius: var(--r-card);
  padding: 6px 10px;
}

.question-text {
  margin: 0;
  font-size: 13px;
  line-height: 1.45;
}

.note-text {
  margin: 3px 0 0;
  font-size: 11.5px;
  color: var(--text-3);
}

.dialog-question {
  margin: 0 0 12px;
  font-size: 13px;
  color: var(--text-2);
  background: var(--surface-sunken);
  border-radius: 10px;
  padding: 10px 14px;
}

.empty-text {
  color: var(--text-3);
  font-size: 13px;
  text-align: center;
  margin: 18px 0;
}

.pager {
  display: flex;
  justify-content: center;
  margin-top: 16px;
}

@media (max-width: 900px) {
  .summary-grid {
    grid-template-columns: repeat(2, 1fr);
  }
}
</style>
