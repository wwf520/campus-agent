<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import http from '@/api/http'
import {
  fetchEvalBatches,
  fetchFeedbackLogs,
  fetchQaLogDetail,
  fetchQaLogs,
  type EvalBatch,
  type FeedbackRow,
  type QaLogDetail,
  type QaLogRow
} from '@/api/logs'

const activeTab = ref('qa')
const loading = ref(false)
const qaRows = ref<QaLogRow[]>([])
const qaTotal = ref(0)
const feedbackRows = ref<FeedbackRow[]>([])
const feedbackTotal = ref(0)
const batches = ref<EvalBatch[]>([])
const qaDetail = ref<QaLogDetail | null>(null)
const detailVisible = ref(false)
const evalRunning = ref(false)

async function runAnswerEval() {
  evalRunning.value = true
  try {
    const response = await http.post('/kb/eval/answer', null, { params: { cases: 12 } })
    const task = response.data.data
    ElMessage.success(`已启动生成对照评测（${task.caseCount} 用例 × 4 方案），完成后刷新批次列表`)
    const batchNo = task.batchNo
    const timer = window.setInterval(async () => {
      const list = await fetchEvalBatches()
      batches.value = list.data.data
      if (batches.value.some((batch) => batch.batchNo === batchNo)) {
        window.clearInterval(timer)
        ElMessage.success(`评测完成：${batchNo}`)
      }
    }, 20000)
    window.setTimeout(() => window.clearInterval(timer), 900000)
  } finally {
    evalRunning.value = false
  }
}

const qaFilters = reactive({
  answerStatus: null as number | null,
  intent: '' as string,
  keyword: '',
  page: 1,
  size: 8
})
const feedbackFilters = reactive({ rating: null as number | null, page: 1, size: 8 })

const STATUS_OPTIONS = [
  { label: '全部状态', value: null },
  { label: '正常', value: 1 },
  { label: '低置信', value: 2 },
  { label: '未命中', value: 3 }
]
const INTENT_OPTIONS = [
  { label: '全部意图', value: '' },
  { label: '政策咨询', value: 'POLICY_QA' },
  { label: '流程办理', value: 'PROCESS_APPLY' },
  { label: '材料准备', value: 'MATERIAL_PREP' },
  { label: '进度查询', value: 'PROGRESS_QUERY' },
  { label: '其他', value: 'OTHER' }
]
const RATING_OPTIONS = [
  { label: '全部评价', value: null },
  { label: '有帮助', value: 1 },
  { label: '没帮助', value: 0 }
]

async function loadQa() {
  loading.value = true
  try {
    const response = await fetchQaLogs({
      answerStatus: qaFilters.answerStatus ?? undefined,
      intent: qaFilters.intent || undefined,
      keyword: qaFilters.keyword || undefined,
      page: qaFilters.page,
      size: qaFilters.size
    })
    qaRows.value = response.data.data.records
    qaTotal.value = response.data.data.total
  } finally {
    loading.value = false
  }
}

function searchQa() {
  qaFilters.page = 1
  loadQa()
}

function qaPageChange(page: number) {
  qaFilters.page = page
  loadQa()
}

async function loadFeedback() {
  const response = await fetchFeedbackLogs({
    rating: feedbackFilters.rating ?? undefined,
    page: feedbackFilters.page,
    size: feedbackFilters.size
  })
  feedbackRows.value = response.data.data.records
  feedbackTotal.value = response.data.data.total
}

function searchFeedback() {
  feedbackFilters.page = 1
  loadFeedback()
}

function feedbackPageChange(page: number) {
  feedbackFilters.page = page
  loadFeedback()
}

async function loadBatches() {
  const response = await fetchEvalBatches()
  batches.value = response.data.data
}

async function openDetail(row: QaLogRow) {
  const response = await fetchQaLogDetail(row.id)
  qaDetail.value = response.data.data
  detailVisible.value = true
}

async function runEval() {
  evalRunning.value = true
  try {
    const response = await http.post('/kb/eval/run', null, { params: { k: 5 } })
    const report = response.data.data
    ElMessage.success(`评测完成：批次 ${report.batchNo}，${report.caseCount} 用例 × 4 方案`)
    await loadBatches()
  } finally {
    evalRunning.value = false
  }
}

function fmt(value?: string | null) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

function statusTone(status: number) {
  if (status === 1) return 'pill--ok'
  if (status === 2) return 'pill--warn'
  return 'pill--danger'
}

function ratingTone(rating?: number | null) {
  if (rating === 1) return 'pill--ok'
  if (rating === 0) return 'pill--danger'
  return ''
}

onMounted(async () => {
  await Promise.all([loadQa(), loadFeedback(), loadBatches()])
})
</script>

<template>
  <section>
<el-tabs v-model="activeTab">
      <el-tab-pane label="问答日志" name="qa">
        <div class="filter-bar">
          <div class="filter-left">
            <el-select v-model="qaFilters.answerStatus" style="width: 130px" @change="searchQa">
              <el-option v-for="option in STATUS_OPTIONS" :key="String(option.value)" :label="option.label" :value="option.value" />
            </el-select>
            <el-select v-model="qaFilters.intent" style="width: 130px" @change="searchQa">
              <el-option v-for="option in INTENT_OPTIONS" :key="option.value" :label="option.label" :value="option.value" />
            </el-select>
            <el-input
              v-model="qaFilters.keyword"
              placeholder="搜索问题关键词"
              clearable
              style="width: 220px"
              @keyup.enter="searchQa"
              @clear="searchQa"
            />
            <el-button @click="searchQa">搜索</el-button>
          </div>
        </div>

        <el-table v-loading="loading" :data="qaRows" class="table-card">
          <el-table-column label="时间" width="150">
            <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="问题" min-width="220">
            <template #default="{ row }">
              <p class="q-text">{{ row.question }}</p>
            </template>
          </el-table-column>
          <el-table-column prop="intentText" label="意图" width="100" />
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <span class="pill" :class="statusTone(row.answerStatus)">{{ row.answerStatusText }}</span>
            </template>
          </el-table-column>
          <el-table-column label="耗时" width="90">
            <template #default="{ row }">{{ row.latencyMs == null ? '—' : row.latencyMs + ' ms' }}</template>
          </el-table-column>
          <el-table-column label="评价" width="90">
            <template #default="{ row }">
              <span v-if="row.feedbackRating == null" class="muted">—</span>
              <span v-else class="pill" :class="ratingTone(row.feedbackRating)">
                {{ row.feedbackRating === 1 ? '有帮助' : '没帮助' }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="90" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
            </template>
          </el-table-column>
        </el-table>
        <p v-if="!qaRows.length && !loading" class="empty-text">暂无问答日志</p>
        <div v-if="qaTotal > qaFilters.size" class="pager">
          <el-pagination
            layout="prev, pager, next"
            :total="qaTotal"
            :page-size="qaFilters.size"
            :current-page="qaFilters.page"
            @current-change="qaPageChange"
          />
        </div>
      </el-tab-pane>

      <el-tab-pane label="用户评价" name="feedback">
        <div class="filter-bar">
          <el-select v-model="feedbackFilters.rating" style="width: 130px" @change="searchFeedback">
            <el-option v-for="option in RATING_OPTIONS" :key="String(option.value)" :label="option.label" :value="option.value" />
          </el-select>
        </div>
        <el-table :data="feedbackRows" class="table-card">
          <el-table-column label="时间" width="150">
            <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="评价" width="100">
            <template #default="{ row }">
              <span class="pill" :class="ratingTone(row.rating)">{{ row.ratingText }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="tags" label="标签" width="120" />
          <el-table-column prop="comment" label="评论" min-width="150" show-overflow-tooltip />
          <el-table-column prop="messageSnippet" label="回答片段" min-width="240" show-overflow-tooltip />
        </el-table>
        <p v-if="!feedbackRows.length" class="empty-text">暂无用户评价</p>
        <div v-if="feedbackTotal > feedbackFilters.size" class="pager">
          <el-pagination
            layout="prev, pager, next"
            :total="feedbackTotal"
            :page-size="feedbackFilters.size"
            :current-page="feedbackFilters.page"
            @current-change="feedbackPageChange"
          />
        </div>
      </el-tab-pane>

      <el-tab-pane label="效果评测" name="eval">
        <div class="eval-head">
          <p class="eval-desc">
            四方案对照：纯向量 / 仅关键词 / 混合 RRF / 混合 + 重排；指标为检索命中率（Recall@5）与平均耗时。
          </p>
          <div class="eval-actions">
            <el-button :loading="evalRunning" @click="runAnswerEval">生成对照评测</el-button>
            <el-button type="primary" plain :loading="evalRunning" @click="runEval">重新运行检索评测</el-button>
          </div>
        </div>
        <div v-for="batch in batches" :key="batch.batchNo" class="card batch-card">
          <div class="batch-head">
            <strong>{{ batch.batchNo }}</strong>
            <span class="muted">{{ fmt(batch.lastAt) }}</span>
          </div>
          <el-table :data="batch.schemes" size="small">
            <el-table-column prop="schemeText" label="方案" min-width="150" />
            <el-table-column prop="cases" label="用例数" width="90" />
            <el-table-column label="命中率" width="110">
              <template #default="{ row }">
                <span class="pill pill--ok">{{ row.hitRate == null ? '—' : row.hitRate + '%' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="平均耗时" width="120">
              <template #default="{ row }">{{ row.avgLatencyMs == null ? '—' : row.avgLatencyMs + ' ms' }}</template>
            </el-table-column>
          </el-table>
        </div>
        <p v-if="!batches.length" class="empty-text">暂无评测批次，点击右上角运行</p>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="detailVisible" title="问答日志详情" width="680px">
      <template v-if="qaDetail">
        <div class="detail-grid">
          <div><span class="k">问题</span><p>{{ qaDetail.question }}</p></div>
          <div v-if="qaDetail.rewrittenQuestion && qaDetail.rewrittenQuestion !== qaDetail.question">
            <span class="k">改写后</span><p>{{ qaDetail.rewrittenQuestion }}</p>
          </div>
          <div class="kv">
            <span class="k">意图</span><span>{{ qaDetail.intentText }}</span>
            <span class="k">状态</span>
            <span class="pill" :class="statusTone(qaDetail.answerStatus)">{{ qaDetail.answerStatusText }}</span>
            <span class="k">耗时</span><span>{{ qaDetail.latencyMs }} ms</span>
            <span class="k">最高分</span><span>{{ qaDetail.topScore ?? '—' }}</span>
          </div>
        </div>

        <h4>Top 召回</h4>
        <el-table :data="qaDetail.topChunks" size="small" max-height="160">
          <el-table-column prop="chunkId" label="Chunk" width="80" />
          <el-table-column prop="rank" label="名次" width="70" />
          <el-table-column prop="vectorRank" label="向量名次" width="90" />
          <el-table-column prop="bm25Rank" label="关键词名次" width="100" />
          <el-table-column prop="rerankScore" label="重排分" width="100" />
        </el-table>

        <h4 v-if="qaDetail.references.length">引用条款</h4>
        <ul v-if="qaDetail.references.length" class="ref-list">
          <li v-for="(ref, index) in qaDetail.references" :key="index">
            {{ ref.docTitle || '文档#' + ref.chunkId }} · {{ ref.clauseNo || '—' }}
          </li>
        </ul>

        <h4 v-if="qaDetail.answerSnippet">回答片段</h4>
        <p v-if="qaDetail.answerSnippet" class="answer-snippet">{{ qaDetail.answerSnippet }}</p>

        <h4 v-if="qaDetail.feedback">用户评价</h4>
        <p v-if="qaDetail.feedback" class="feedback-line">
          <span class="pill" :class="ratingTone(qaDetail.feedback.rating)">
            {{ qaDetail.feedback.rating === 1 ? '有帮助' : '没帮助' }}
          </span>
          <span v-if="qaDetail.feedback.tags">标签：{{ qaDetail.feedback.tags }}</span>
          <span v-if="qaDetail.feedback.comment">评论：{{ qaDetail.feedback.comment }}</span>
        </p>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.pill--warn {
  background: var(--warn-soft);
  color: var(--warn);
}

.pill--danger {
  background: rgba(215, 0, 21, 0.1);
  color: #d70015;
}

.filter-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}

.filter-left {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.table-card {
  background: var(--surface);
  border: 1px solid var(--sep);
  border-radius: var(--r-card);
  padding: 6px 10px;
}

.q-text {
  margin: 0;
  font-size: 13px;
  line-height: 1.45;
}

.muted {
  color: var(--text-3);
  font-size: 12px;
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

.eval-actions {
  display: flex;
  gap: 8px;
}

.eval-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}

.eval-desc {
  margin: 0;
  color: var(--text-2);
  font-size: 12.5px;
}

.batch-card {
  padding: 16px 20px;
  margin-bottom: 12px;
}

.batch-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
  font-size: 13px;
}

.detail-grid {
  display: grid;
  gap: 10px;
  margin-bottom: 10px;
}

.detail-grid .k {
  display: inline-block;
  font-size: 11.5px;
  color: var(--text-3);
  margin-right: 8px;
}

.detail-grid p {
  margin: 2px 0 0;
  font-size: 13px;
}

.detail-grid .kv {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12.5px;
}

h4 {
  margin: 14px 0 8px;
  font-size: 13px;
  font-weight: 650;
}

.ref-list {
  margin: 0;
  padding-left: 18px;
  font-size: 12.5px;
  color: var(--text-2);
  line-height: 1.7;
}

.answer-snippet {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--text-2);
  background: var(--surface-sunken);
  border-radius: 10px;
  padding: 10px 14px;
  white-space: pre-wrap;
}

.feedback-line {
  display: flex;
  gap: 10px;
  align-items: center;
  flex-wrap: wrap;
  font-size: 12.5px;
  color: var(--text-2);
}
</style>
