<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import AppIcon from '@/components/AppIcon.vue'
import {
  approveApplication,
  confirmApplicationMaterial,
  downloadMaterialAttachment,
  rejectApplication,
  fetchApplicationTimeline,
  fetchReminders,
  markReminderRead,
  resubmitApplication,
  withdrawApplication,
  type ApplicationTimeline,
  type MaterialAttachmentInfo,
  type ReminderRow
} from '@/api/biz'
import { downloadBlob } from '@/utils/download'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const permissions = auth.user?.perms ?? []
const isApprover = computed(() => permissions.includes('application:approve'))
const detail = ref<ApplicationTimeline | null>(null)
const reminders = ref<ReminderRow[]>([])
const loading = ref(false)
const applicationId = computed(() => Number(route.query.id) || 0)

async function load() {
  if (!applicationId.value) {
    ElMessage.warning('缺少办件 ID，返回我的办件')
    router.replace('/applications')
    return
  }
  loading.value = true
  try {
    const [detailResponse, reminderResponse] = await Promise.all([
      fetchApplicationTimeline(applicationId.value),
      fetchReminders({ applicationId: applicationId.value })
    ])
    detail.value = detailResponse.data.data
    reminders.value = reminderResponse.data.data
  } finally {
    loading.value = false
  }
}

const activeStep = computed(() => {
  if (!detail.value) return 0
  if (detail.value.status === 3 || detail.value.status === 5) {
    return detail.value.steps.length
  }
  const current = detail.value.currentStepNo || 1
  return Math.max(0, Math.min(current - 1, detail.value.steps.length))
})

const statusTone = computed(() => {
  const status = detail.value?.status
  if (status === 3 || status === 5) return 'pill--ok'
  if (status === 4) return 'pill--warn'
  if (status === 1 || status === 2) return 'pill--accent'
  return ''
})

const isApproved = computed(() => detail.value?.status === 3 || detail.value?.status === 5)

function fmt(value?: string | null) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

function eventTone(type: string) {
  switch (type) {
    case 'APPROVE':
      return 'tl-ok'
    case 'REJECT':
      return 'tl-danger'
    case 'CURRENT':
      return 'tl-accent'
    case 'DEADLINE':
      return 'tl-warn'
    case 'WITHDRAW':
      return 'tl-muted'
    default:
      return ''
  }
}

async function handleAction(code: number, label: string) {
  if (!detail.value) return
  if (code === 1) {
    await ElMessageBox.confirm(`确认同意办件 ${detail.value.appNo} 吗？`, label, {
      type: 'info', confirmButtonText: '同意', cancelButtonText: '取消'
    })
    const response = await approveApplication(detail.value.applicationId)
    ElMessage.success(response.data.data.message)
  } else if (code === 2) {
    const { value } = await ElMessageBox.prompt('请填写驳回原因（将通知申请人）', '驳回办件', {
      type: 'warning',
      confirmButtonText: '驳回',
      cancelButtonText: '取消',
      inputValidator: (input: string) => (input && input.trim() ? true : '驳回原因必填')
    })
    const response = await rejectApplication(detail.value.applicationId, value.trim())
    ElMessage.success(response.data.data.message)
  } else {
    const isWithdraw = code === 4
    await ElMessageBox.confirm(
      isWithdraw
        ? `确定撤回办件 ${detail.value.appNo} 吗？`
        : `确认重新提交办件 ${detail.value.appNo} 吗？办件将回到第 1 步重新审批。`,
      label,
      { type: isWithdraw ? 'warning' : 'info', confirmButtonText: label, cancelButtonText: '取消' }
    )
    const response = isWithdraw
      ? await withdrawApplication(detail.value.applicationId)
      : await resubmitApplication(detail.value.applicationId)
    ElMessage.success(response.data.data.message)
  }
  await router.push('/applications')
}

async function readReminder(reminder: ReminderRow) {
  await markReminderRead(reminder.id)
  reminder.status = 2
  reminder.statusText = '已读'
}

const formFields = computed(() => detail.value?.formFields || [])
const submissionMaterials = computed(() => detail.value?.materials || [])
const activeApplication = computed(() => detail.value?.status === 1 || detail.value?.status === 2)
const submitSourceLabel = computed(() => {
  if (!detail.value?.submittedFrom) return ''
  return detail.value.submittedFrom === 'WEB' ? '在线表单提交' : '对话辅助提交'
})

function materialLabel(state?: string) {
  if (state === 'AUTO_COLLECTED') return '系统归集 · 免提交'
  if (state === 'MISSING') return '未见提交记录'
  return ''
}

function materialTone(state?: string) {
  return state === 'AUTO_COLLECTED' ? 'pill--ok' : 'pill--warn'
}

function confirmTone(status?: number) {
  return status === 1 ? 'pill--ok' : 'pill--warn'
}

function formatSize(size?: number | null) {
  if (!size) {
    return ''
  }
  if (size < 1024 * 1024) {
    return `${Math.max(1, Math.round(size / 1024))} KB`
  }
  return `${(size / 1024 / 1024).toFixed(1)} MB`
}

async function downloadAttachment(attachment: MaterialAttachmentInfo) {
  try {
    const response = await downloadMaterialAttachment(attachment.attachmentId)
    downloadBlob(response.data as Blob, attachment.fileName)
  } catch {
    // 错误提示由 HTTP 拦截器统一处理
  }
}

async function confirmPaper(material: { materialId: number; name: string }) {
  if (!detail.value) return
  try {
    await ElMessageBox.confirm(`确认学生已线下提交《${material.name}》纸质材料吗？`, '确认纸质材料', {
      type: 'info', confirmButtonText: '确认已提交', cancelButtonText: '取消'
    })
  } catch {
    return
  }
  const response = await confirmApplicationMaterial(detail.value.applicationId, material.materialId, 1)
  ElMessage.success(response.data.data.message)
  await load()
}

onMounted(load)
</script>

<template>
  <section v-loading="loading">
<template v-if="detail">
      <div class="card head-card" :class="{ 'is-approved': isApproved }">
        <div class="head-info">
          <h2>{{ detail.itemName || '未知事项' }}</h2>
          <div class="head-pills">
            <span class="pill status-pill" :class="statusTone">
              <AppIcon v-if="isApproved" name="check" :size="12" />
              {{ detail.statusText }}
            </span>
            <span class="pill">{{ detail.appNo }}</span>
            <span v-if="detail.deadlineDate" class="pill">预计办结 {{ detail.deadlineDate }}</span>
            <span v-if="detail.finishedAt" class="pill pill--ok">办结于 {{ fmt(detail.finishedAt) }}</span>
          </div>
        </div>
        <div class="head-actions">
          <el-button
            v-for="action in detail.allowedActions"
            :key="action.code"
            :type="action.code === 4 ? 'default' : 'warning'"
            plain
            @click="handleAction(action.code, action.label)"
          >
            {{ action.label }}
          </el-button>
          <el-button @click="router.push('/applications')">返回列表</el-button>
        </div>
      </div>

      <div v-if="detail.rejectReason" class="card reject-banner">
        驳回原因：{{ detail.rejectReason }}
      </div>

      <div v-if="isApprover" class="card section submission-card">
        <div class="submission-head">
          <h3>学生提交的材料信息</h3>
          <div class="submission-meta">
            <span v-if="detail.applicantName" class="pill">申请人：{{ detail.applicantName }}</span>
            <span v-if="detail.applicantNo" class="pill">{{ detail.applicantNo }}</span>
            <span v-if="submitSourceLabel" class="pill">{{ submitSourceLabel }}</span>
            <span v-if="detail.submittedAt" class="pill">提交于 {{ fmt(detail.submittedAt) }}</span>
          </div>
        </div>
        <div class="submission-grid">
          <div class="sub-block">
            <h4>申请表信息</h4>
            <dl v-if="formFields.length" class="field-list">
              <template v-for="field in formFields" :key="field.key">
                <dt>{{ field.label }}</dt>
                <dd>{{ field.value }}</dd>
              </template>
            </dl>
            <p v-else class="empty-text">暂无表单信息</p>
          </div>
          <div class="sub-block">
            <h4>材料准备情况（学生确认 · 辅导员确认纸质件）</h4>
            <ul v-if="submissionMaterials.length" class="material-list">
              <li v-for="material in submissionMaterials" :key="material.name" class="material-row">
                <div class="material-line">
                  <div class="material-main">
                    <span class="material-name">{{ material.name }}</span>
                    <span
                      v-if="materialLabel(material.state)"
                      class="pill"
                      :class="materialTone(material.state)"
                    >
                      {{ materialLabel(material.state) }}
                    </span>
                    <span v-if="material.offlinePaper" class="pill">需线下提交纸质版</span>
                    <span v-if="material.needUpload" class="pill">需上传附件</span>
                    <span v-if="material.needSeal" class="pill">需盖章</span>
                    <span v-if="material.copies > 1" class="pill">{{ material.copies }} 份</span>
                    <span v-if="!material.required" class="pill">非必需</span>
                  </div>
                  <span v-if="material.source" class="material-src">来源：{{ material.source }}</span>
                </div>
                <div v-if="material.attachments?.length" class="material-files">
                  <span class="material-src">已上传附件：</span>
                  <button
                    v-for="attachment in material.attachments"
                    :key="attachment.attachmentId"
                    type="button"
                    class="attachment-chip"
                    :title="`点击下载 ${attachment.fileName}`"
                    @click="downloadAttachment(attachment)"
                  >
                    {{ attachment.fileName }}
                    <span v-if="attachment.fileSize" class="attachment-size">{{ formatSize(attachment.fileSize) }}</span>
                  </button>
                </div>
                <div v-else-if="material.needUpload" class="material-files">
                  <span class="material-src">学生尚未上传附件</span>
                </div>
                <div v-if="material.offlinePaper" class="paper-confirm">
                  <span class="pill" :class="confirmTone(material.confirmStatus)">
                    辅导员确认：{{ material.confirmStatusText || '待确认' }}
                  </span>
                  <span v-if="material.confirmedBy" class="material-src">
                    {{ material.confirmedBy }}{{ material.confirmedAt ? ' · ' + fmt(material.confirmedAt) : '' }}
                  </span>
                  <span v-if="material.confirmRemark" class="material-src">说明：{{ material.confirmRemark }}</span>
                  <template v-if="activeApplication">
                    <el-button
                      v-if="material.confirmStatus !== 1"
                      size="small"
                      type="primary"
                      plain
                      @click="confirmPaper(material)"
                    >
                      确认已提交
                    </el-button>
                  </template>
                  <span v-if="material.required && material.confirmStatus !== 1" class="material-src">
                    必需纸材料确认已提交后方可同意办件
                  </span>
                </div>
              </li>
            </ul>
            <p v-else class="empty-text">暂无材料信息</p>
          </div>
        </div>
      </div>

      <div class="card section">
        <h3>节点进度</h3>
        <el-steps v-if="detail.steps.length" :active="activeStep" finish-status="success" align-center>
          <el-step
            v-for="step in detail.steps"
            :key="step.id"
            :title="step.stepName"
            :description="step.duration || ''"
          />
        </el-steps>
        <p v-else class="empty-text">该事项未配置办理节点</p>
      </div>

      <div class="grid-2">
        <div class="card section">
          <h3>动态时间线</h3>
          <ul class="timeline">
            <li
              v-for="(event, index) in detail.events"
              :key="index"
              class="tl-item"
              :class="eventTone(event.type)"
            >
              <span class="tl-dot" />
              <div class="tl-body">
                <div class="tl-title">{{ event.title }}</div>
                <p v-if="event.description" class="tl-desc">{{ event.description }}</p>
                <span class="tl-time">{{ fmt(event.time) }}</span>
              </div>
            </li>
          </ul>
        </div>

        <div class="card section">
          <h3>节点提醒</h3>
          <div v-if="reminders.length" class="reminder-list">
            <div
              v-for="reminder in reminders"
              :key="reminder.id"
              class="reminder-item"
              :class="{ 'is-unread': reminder.status !== 2 }"
            >
              <div class="reminder-head">
                <span
                  class="pill"
                  :class="reminder.reminderType === 'DEADLINE_SOON' ? 'pill--warn' : 'pill--accent'"
                >
                  {{ reminder.typeText }}
                </span>
                <span class="tl-time">{{ fmt(reminder.remindAt) }}</span>
                <el-button
                  v-if="reminder.status !== 2"
                  link
                  type="primary"
                  size="small"
                  @click="readReminder(reminder)"
                >
                  标记已读
                </el-button>
              </div>
              <p class="reminder-content">{{ reminder.content }}</p>
            </div>
          </div>
          <p v-else class="empty-text">暂无提醒记录</p>
        </div>
      </div>
    </template>
  </section>
</template>

<style scoped>
.pill--warn {
  background: var(--warn-soft);
  color: var(--warn);
}

.head-card {
  padding: 20px 24px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 18px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.head-card.is-approved {
  border-color: var(--ok-border);
}

.head-card.is-approved .status-pill {
  gap: 4px;
  padding: 3px 11px;
  color: #fff;
  background: linear-gradient(135deg, #248a3d, #34c759);
}

.head-info h2 {
  margin: 0 0 10px;
  font-size: 20px;
  font-weight: 680;
}

.head-pills {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.head-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.reject-banner {
  padding: 12px 18px;
  margin-bottom: 14px;
  border-left: 3px solid #d70015;
  color: #d70015;
  font-size: 13px;
}

.section {
  padding: 20px 24px;
  margin-bottom: 14px;
}

.section h3 {
  margin: 0 0 16px;
  font-size: 15px;
  font-weight: 650;
}

.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}

.timeline {
  list-style: none;
  margin: 0;
  padding: 0;
}

.tl-item {
  position: relative;
  padding: 0 0 20px 26px;
}

.tl-item::before {
  content: '';
  position: absolute;
  left: 5px;
  top: 14px;
  bottom: 0;
  width: 2px;
  background: var(--sep);
}

.tl-item:last-child::before {
  display: none;
}

.tl-dot {
  position: absolute;
  left: 0;
  top: 5px;
  width: 12px;
  height: 12px;
  border-radius: 50%;
  background: var(--surface);
  border: 2px solid var(--text-3);
}

.tl-ok .tl-dot {
  border-color: var(--ok);
  background: var(--ok-soft);
}

.tl-danger .tl-dot {
  border-color: #d70015;
  background: rgba(215, 0, 21, 0.1);
}

.tl-accent .tl-dot {
  border-color: var(--accent);
  background: var(--accent-soft);
}

.tl-warn .tl-dot {
  border-color: #ff9f0a;
  background: rgba(255, 159, 10, 0.14);
}

.tl-muted .tl-dot {
  border-color: var(--text-3);
  background: var(--surface-sunken);
}

.tl-title {
  font-size: 13.5px;
  font-weight: 600;
}

.tl-desc {
  margin: 3px 0;
  font-size: 12.5px;
  color: var(--text-2);
}

.tl-time {
  font-size: 11.5px;
  color: var(--text-3);
}

.reminder-list {
  display: grid;
  gap: 10px;
}

.reminder-item {
  border: 1px solid var(--sep);
  border-radius: 12px;
  padding: 10px 14px;
  background: var(--surface-sunken);
}

.reminder-item.is-unread {
  background: var(--accent-soft);
  border-color: var(--accent-soft-2);
}

.reminder-head {
  display: flex;
  align-items: center;
  gap: 10px;
}

.reminder-content {
  margin: 6px 0 0;
  font-size: 12.5px;
  color: var(--text-2);
  line-height: 1.5;
}

.empty-text {
  color: var(--text-3);
  font-size: 13px;
  margin: 0;
}

.submission-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.submission-head h3 {
  margin: 0;
}

.submission-meta {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.submission-grid {
  display: grid;
  grid-template-columns: 1.15fr 1fr;
  gap: 22px;
}

.sub-block h4 {
  margin: 0 0 10px;
  font-size: 13px;
  font-weight: 650;
  color: var(--text-2);
}

.field-list {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 8px 16px;
  margin: 0;
}

.field-list dt {
  font-size: 12.5px;
  color: var(--text-3);
  white-space: nowrap;
}

.field-list dd {
  margin: 0;
  font-size: 13px;
  color: var(--text);
  word-break: break-word;
  line-height: 1.5;
}

.material-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 8px;
}

.material-row {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 6px;
  border: 1px solid var(--sep);
  border-radius: 10px;
  padding: 8px 12px;
  background: var(--surface-sunken);
}

.material-line {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.material-main {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.material-name {
  font-size: 13px;
  font-weight: 600;
}

.material-src {
  font-size: 11.5px;
  color: var(--text-3);
}

.material-files {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  padding-top: 6px;
  border-top: 1px dashed var(--sep);
}

.attachment-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border: 1px solid var(--accent-soft-2);
  background: var(--accent-soft);
  color: var(--accent);
  border-radius: 8px;
  padding: 3px 10px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  font-family: inherit;
}

.attachment-chip:hover {
  opacity: 0.85;
}

.attachment-size {
  font-size: 11px;
  font-weight: 500;
  color: var(--text-2);
}

.paper-confirm {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  padding-top: 6px;
  border-top: 1px dashed var(--sep);
}

@media (max-width: 860px) {
  .grid-2,
  .submission-grid {
    grid-template-columns: 1fr;
  }
}
</style>
