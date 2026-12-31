<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import AppIcon from '@/components/AppIcon.vue'
import {
  deleteApplication,
  fetchApplicationFilterOptions,
  fetchHandledApplications,
  fetchMyApplications,
  fetchPendingApplications,
  fetchUnreadReminderCount,
  resubmitApplication,
  withdrawApplication,
  type ApplicationFilterOptions,
  type MyApplicationRow
} from '@/api/biz'

const router = useRouter()
const auth = useAuthStore()
const permissions = auth.user?.perms ?? []
const isApprover = computed(() => permissions.includes('application:approve'))
const mode = ref<'mine' | 'pending' | 'handled'>(
  permissions.includes('application:approve') ? 'pending' : 'mine'
)

const filterOptions = ref<ApplicationFilterOptions>({
  colleges: [],
  majors: [],
  grades: [],
  classNames: []
})

async function loadFilterOptions() {
  if (!isApprover.value) return
  try {
    const response = await fetchApplicationFilterOptions()
    filterOptions.value = response.data.data
  } catch {
    // 加载失败时筛选下拉为空，不影响列表
  }
}

function resetFilters() {
  filters.keyword = ''
  filters.college = null
  filters.major = ''
  filters.grade = ''
  filters.className = ''
  filters.page = 1
  load()
}

const hasFilters = computed(() =>
  Boolean(filters.keyword || filters.college || filters.major || filters.grade || filters.className)
)

async function switchMode(next: 'mine' | 'pending' | 'handled') {
  if (mode.value === next) {
    return
  }
  mode.value = next
  filters.page = 1
  filters.status = null
  filters.action = null
  filters.keyword = ''
  filters.college = null
  filters.major = ''
  filters.grade = ''
  filters.className = ''
  await load()
}
const rows = ref<MyApplicationRow[]>([])
const total = ref(0)
const loading = ref(false)
const unread = ref(0)
const filters = reactive({
  status: null as number | null,
  action: null as number | null,
  keyword: '',
  college: null as number | null,
  major: '',
  grade: '',
  className: '',
  page: 1,
  size: 5
})

const statusOptions: Array<{ label: string; value: number | null }> = [
  { label: '全部', value: null },
  { label: '已提交', value: 1 },
  { label: '审核中', value: 2 },
  { label: '已通过', value: 3 },
  { label: '已驳回', value: 4 },
  { label: '已取消', value: 6 }
]

const handledActionOptions: Array<{ label: string; value: number | null }> = [
  { label: '全部', value: null },
  { label: '已通过', value: 1 },
  { label: '已驳回', value: 2 }
]

async function load() {
  loading.value = true
  try {
    const common = {
      keyword: filters.keyword || undefined,
      college: filters.college ?? undefined,
      major: filters.major || undefined,
      grade: filters.grade || undefined,
      className: filters.className || undefined
    }
    if (mode.value === 'pending') {
      const response = await fetchPendingApplications({ ...common, page: filters.page, size: filters.size })
      rows.value = response.data.data.records
      total.value = response.data.data.total
    } else if (mode.value === 'handled') {
      const response = await fetchHandledApplications({
        ...common,
        action: filters.action ?? undefined,
        page: filters.page,
        size: filters.size
      })
      rows.value = response.data.data.records
      total.value = response.data.data.total
    } else {
      const response = await fetchMyApplications({
        ...common,
        status: filters.status ?? undefined,
        page: filters.page,
        size: filters.size
      })
      rows.value = response.data.data.records
      total.value = response.data.data.total
    }
  } finally {
    loading.value = false
  }
}

async function loadUnread() {
  try {
    const response = await fetchUnreadReminderCount()
    unread.value = response.data.data.unread
  } catch {
    unread.value = 0
  }
}

function applyStatus(value: number | null) {
  filters.status = value
  filters.page = 1
  load()
}

function applyAction(value: number | null) {
  filters.action = value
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

function rowApproved(row: MyApplicationRow) {
  if (mode.value === 'handled') {
    return row.myAction === 1
  }
  return row.status === 3 || row.status === 5
}

function rowStatusText(row: MyApplicationRow) {
  if (mode.value === 'handled') {
    return row.myStatusText || '已审批'
  }
  return row.statusText
}

function rowStatusTone(row: MyApplicationRow) {
  if (mode.value === 'handled') {
    if (row.myAction === 1) return 'pill--ok'
    if (row.myAction === 2) return 'pill--warn'
    return ''
  }
  if (row.status === 3 || row.status === 5) return 'pill--ok'
  if (row.status === 4) return 'pill--warn'
  if (row.status === 1 || row.status === 2) return 'pill--accent'
  return ''
}

function can(row: MyApplicationRow, code: number) {
  return row.allowedActions.some((action) => action.code === code)
}

function fmt(value?: string | null) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

function openProgress(row: MyApplicationRow) {
  router.push({ path: '/progress', query: { id: String(row.applicationId) } })
}

async function withdraw(row: MyApplicationRow) {
  await ElMessageBox.confirm(
    `确定撤回办件 ${row.appNo} 吗？撤回后如需继续办理请重新提交。`,
    '撤回办件',
    { type: 'warning', confirmButtonText: '撤回', cancelButtonText: '取消' }
  )
  const response = await withdrawApplication(row.applicationId)
  ElMessage.success(response.data.data.message)
  await Promise.all([load(), loadUnread()])
}

async function removeApplication(row: MyApplicationRow) {
  await ElMessageBox.confirm(
    `确定删除已取消的办件 ${row.appNo} 吗？删除后记录与提醒将一并清除，不可恢复。`,
    '删除办件',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
  )
  await deleteApplication(row.applicationId)
  ElMessage.success('办件已删除')
  await load()
}

async function resubmit(row: MyApplicationRow) {
  await ElMessageBox.confirm(
    `确认重新提交办件 ${row.appNo} 吗？办件将回到第 1 步重新审批。`,
    '重新提交',
    { type: 'info', confirmButtonText: '提交', cancelButtonText: '取消' }
  )
  const response = await resubmitApplication(row.applicationId)
  ElMessage.success(response.data.data.message)
  await Promise.all([load(), loadUnread()])
}

onMounted(() => {
  load()
  loadUnread()
  loadFilterOptions()
})
</script>

<template>
  <section v-loading="loading">
    <div v-if="isApprover" class="mode-tabs">
      <button type="button" class="mode-tab" :class="{ 'is-on': mode === 'pending' }" @click="switchMode('pending')">
        待我审批
      </button>
      <button type="button" class="mode-tab" :class="{ 'is-on': mode === 'handled' }" @click="switchMode('handled')">
        我已审批
      </button>
      <button type="button" class="mode-tab" :class="{ 'is-on': mode === 'mine' }" @click="switchMode('mine')">
        我的办件
      </button>
    </div>

    <div class="filter-bar">
      <div class="filter-left-group">
        <div v-if="mode !== 'pending'" class="chips">
          <button
            v-for="option in mode === 'handled' ? handledActionOptions : statusOptions"
            :key="String(option.value)"
            type="button"
            class="chip"
            :class="{ 'is-on': mode === 'handled' ? filters.action === option.value : filters.status === option.value }"
            @click="mode === 'handled' ? applyAction(option.value) : applyStatus(option.value)"
          >
            {{ option.label }}
          </button>
        </div>
        <el-input
          v-model="filters.keyword"
          class="search-input"
          placeholder="搜索申请人姓名/学号/办件编号/事项"
          clearable
          @keyup.enter="search"
          @clear="search"
        >
          <template #append>
            <el-button @click="search">搜索</el-button>
          </template>
        </el-input>
        <template v-if="isApprover">
          <el-select v-model="filters.college" placeholder="学院" clearable style="width: 160px" @change="search">
            <el-option v-for="college in filterOptions.colleges" :key="college.id" :label="college.orgName" :value="college.id" />
          </el-select>
          <el-select v-model="filters.major" placeholder="专业" clearable filterable style="width: 170px" @change="search">
            <el-option v-for="major in filterOptions.majors" :key="major" :label="major" :value="major" />
          </el-select>
          <el-select v-model="filters.grade" placeholder="年级" clearable style="width: 100px" @change="search">
            <el-option v-for="grade in filterOptions.grades" :key="grade" :label="`${grade} 级`" :value="grade" />
          </el-select>
          <el-select v-model="filters.className" placeholder="班级" clearable filterable style="width: 190px" @change="search">
            <el-option v-for="className in filterOptions.classNames" :key="className" :label="className" :value="className" />
          </el-select>
          <el-button v-if="hasFilters" plain @click="resetFilters">重置</el-button>
        </template>
      </div>
      <span v-if="unread > 0" class="pill pill--accent">{{ unread }} 条未读提醒</span>
    </div>

    <div v-if="rows.length" class="app-list">
      <article
        v-for="row in rows"
        :key="row.applicationId"
        class="card app-card"
        :class="{ 'is-approved': rowApproved(row) }"
      >
        <div class="app-main" :class="{ 'without-bar': isApprover }">
          <div class="app-line">
            <h2>{{ row.itemName || '未知事项' }}</h2>
            <span class="pill status-pill" :class="rowStatusTone(row)">
              <AppIcon v-if="rowApproved(row)" name="check" :size="12" />
              {{ rowStatusText(row) }}
            </span>
          </div>
          <p class="app-no">
            {{ row.appNo }}
            <template v-if="!isApprover && row.totalSteps > 0"> · 第 {{ Math.min(row.currentStepNo, row.totalSteps) }}/{{ row.totalSteps }} 步</template>
            <template v-if="(mode === 'pending' || mode === 'handled') && row.applicantName">
              · 申请人 {{ row.applicantName }}<template v-if="row.applicantNo">（{{ row.applicantNo }}）</template>
            </template>
          </p>
          <p
            v-if="(mode === 'pending' || mode === 'handled') && (row.college || row.major || row.grade || row.className)"
            class="app-no"
          >
            <template v-if="row.college">{{ row.college }}</template>
            <template v-if="row.major"> · {{ row.major }}</template>
            <template v-if="row.grade"> · {{ row.grade }} 级</template>
            <template v-if="row.className"> · {{ row.className }}</template>
          </p>
          <div v-if="!isApprover" class="bar">
            <div class="bar-fill" :style="{ width: row.progressPercent + '%' }" />
          </div>
          <div class="meta">
            <span>提交 {{ fmt(row.submittedAt) }}</span>
            <template v-if="mode === 'handled'">
              <span v-if="rowApproved(row)" class="approved-note">我已审批通过</span>
              <span v-else-if="row.myAction === 2" class="rejected-note">我已驳回</span>
              <span v-if="row.myHandledAt">审批时间 {{ fmt(row.myHandledAt) }}</span>
            </template>
            <template v-else>
              <span v-if="rowApproved(row)" class="approved-note">
                {{ row.status === 5 ? '流程已办结' : '全部节点已通过' }}
              </span>
              <span v-else>预计办结 {{ row.deadlineDate || '—' }}</span>
            </template>
            <span>最近更新 {{ fmt(row.updatedAt) }}</span>
            <span v-if="mode !== 'handled' && row.rejectReason" class="danger">驳回原因：{{ row.rejectReason }}</span>
          </div>
        </div>
        <div class="app-actions">
          <el-button
            :type="rowApproved(row) ? 'success' : 'primary'"
            plain
            @click="openProgress(row)"
          >
            {{ mode === 'pending' ? '去审批' : '查看进度' }}
          </el-button>
          <template v-if="mode === 'mine'">
            <el-button v-if="can(row, 4)" @click="withdraw(row)">撤回</el-button>
            <el-button v-if="can(row, 5)" type="warning" plain @click="resubmit(row)">重新提交</el-button>
            <el-button v-if="row.status === 6" @click="removeApplication(row)">删除</el-button>
          </template>
        </div>
      </article>
    </div>

    <div v-else class="card empty">
      <p>暂无符合条件的办件</p>
      <el-button type="primary" plain @click="router.push('/hall')">去办事大厅</el-button>
    </div>

    <div v-if="total > filters.size" class="pager">
      <el-pagination
        layout="prev, pager, next"
        :total="total"
        :page-size="filters.size"
        :current-page="filters.page"
        @current-change="changePage"
      />
    </div>
  </section>
</template>

<style scoped>
.mode-tabs {
  display: flex;
  gap: 8px;
  margin-top: 14px;
}

.mode-tab {
  border: 1px solid var(--sep-strong);
  background: var(--surface);
  color: var(--text-2);
  border-radius: 10px;
  padding: 7px 18px;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}

.mode-tab.is-on {
  background: var(--accent);
  border-color: var(--accent);
  color: #fff;
}

.head-chips {
  display: flex;
  gap: 8px;
  align-items: center;
}

.pill--warn {
  background: var(--warn-soft);
  color: var(--warn);
}

.filter-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  margin: 18px 0;
  flex-wrap: wrap;
}

.filter-left-group {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  flex: 1;
  min-width: 0;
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

.app-list {
  display: grid;
  gap: 14px;
}

.app-card {
  padding: 18px 22px;
  display: flex;
  justify-content: space-between;
  gap: 20px;
  align-items: center;
}

/* -------- 已通过办件：仅用细边框与绿色胶囊、进度条区分 -------- */
.app-card.is-approved {
  border-color: var(--ok-border);
}

.app-card.is-approved .status-pill {
  gap: 4px;
  padding: 3px 11px;
  color: #fff;
  background: linear-gradient(135deg, #248a3d, #34c759);
}

.app-card.is-approved .bar-fill {
  background: linear-gradient(90deg, #1d7a34, #34c759);
}

.approved-note {
  color: var(--ok);
  font-weight: 600;
}

.rejected-note {
  color: var(--warn);
  font-weight: 600;
}

.app-main {
  flex: 1;
  min-width: 0;
}

.app-line {
  display: flex;
  align-items: center;
  gap: 10px;
}

.app-line h2 {
  font-size: 16.5px;
  font-weight: 650;
  margin: 0;
}

.app-no {
  margin: 5px 0 10px;
  font-size: 12px;
  color: var(--text-3);
  font-family: var(--mono);
}

.app-main.without-bar .app-no {
  margin-bottom: 0;
}

.bar {
  height: 6px;
  border-radius: 980px;
  background: var(--surface-sunken);
  overflow: hidden;
  max-width: 460px;
}

.bar-fill {
  height: 100%;
  border-radius: 980px;
  background: linear-gradient(90deg, var(--accent), #64a8ff);
  transition: width 0.3s ease;
}

.meta {
  display: flex;
  gap: 16px;
  flex-wrap: wrap;
  margin-top: 10px;
  font-size: 12px;
  color: var(--text-3);
}

.danger {
  color: #d70015;
}

.app-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.empty {
  padding: 48px 24px;
  text-align: center;
  color: var(--text-2);
}

.empty p {
  margin-bottom: 14px;
}

.pager {
  display: flex;
  justify-content: center;
  margin-top: 20px;
}

@media (max-width: 720px) {
  .app-card {
    flex-direction: column;
    align-items: flex-start;
  }

  .app-actions {
    justify-content: flex-start;
  }
}
</style>
