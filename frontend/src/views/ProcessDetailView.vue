<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  fetchCategories,
  fetchItemDetail,
  fetchItemTemplate,
  fillItemTemplate,
  type BizCategory,
  type BizCondition,
  type BizItemDetail,
  type BizItemMaterial
} from '@/api/biz'
import { downloadBlob } from '@/utils/download'

const route = useRoute()
const router = useRouter()
const detail = ref<BizItemDetail | null>(null)
const categories = ref<BizCategory[]>([])
const loading = ref(false)
const templateConfigured = ref(false)

const SLOT_LABELS: Record<string, string> = {
  grade: '年级',
  college: '学院',
  difficultyLevel: '困难等级',
  studentStatus: '学籍状态',
  enrollmentStatus: '学籍状态',
  leaveType: '请假类型',
  timeRange: '起止时间'
}

const OPERATOR_LABELS: Record<string, string> = {
  eq: '等于',
  neq: '不等于',
  in: '属于',
  gte: '不低于',
  lte: '不高于',
  exists: '需已具备'
}

async function load() {
  const id = Number(route.query.id)
  if (!id) {
    ElMessage.warning('缺少事项 ID，返回办事大厅')
    router.replace('/hall')
    return
  }
  loading.value = true
  try {
    const [detailResponse, categoryResponse, templateResponse] = await Promise.all([
      fetchItemDetail(id),
      fetchCategories(),
      fetchItemTemplate(id).catch(() => null)
    ])
    detail.value = detailResponse.data.data
    categories.value = categoryResponse.data.data
    templateConfigured.value = !!templateResponse?.data?.data?.configured
  } finally {
    loading.value = false
  }
}

function categoryName(categoryId?: number) {
  return categories.value.find((category) => category.id === categoryId)?.categoryName || ''
}

function conditionText(condition: BizCondition) {
  const label = SLOT_LABELS[condition.conditionType] || condition.conditionType
  const operator = OPERATOR_LABELS[condition.operator] || condition.operator
  let values = ''
  try {
    const parsed = JSON.parse(condition.valueJson || '{}')
    if (Array.isArray(parsed.values)) {
      values = parsed.values.join(' / ')
    } else if (parsed.value !== undefined) {
      values = String(parsed.value)
    }
  } catch {
    values = ''
  }
  return `${label} ${operator}${values ? '：' + values : ''}`
}

function askAssistant() {
  router.push('/chat')
}

function startApply() {
  if (detail.value) {
    router.push({ path: '/form', query: { itemId: String(detail.value.item.id) } })
  }
}

function canDownloadApplyForm(material: BizItemMaterial) {
  return templateConfigured.value && (material.obtainWay || '').includes('下载')
}

async function downloadApplyForm(material: BizItemMaterial) {
  if (!detail.value) return
  try {
    const response = await fillItemTemplate(detail.value.item.id, {})
    downloadBlob(response.data as Blob, `${detail.value.item.itemName}-${material.materialName}.docx`)
    ElMessage.success('申请表模板已开始下载')
  } catch {
    // 错误提示由 HTTP 拦截器统一处理
  }
}

onMounted(load)
</script>

<template>
  <section v-loading="loading">
    <template v-if="detail">
      <div class="detail-head card">
        <div class="head-main">
          <div class="head-pills">
            <span class="pill pill--accent">{{ categoryName(detail.item.categoryId) }}</span>
            <span v-if="detail.item.onlineAvailable" class="pill pill--ok">可在线办理</span>
            <span class="pill" v-if="detail.item.timeLimit">时限 {{ detail.item.timeLimit }}</span>
            <span class="pill" v-if="detail.item.expectedDays">预计 {{ detail.item.expectedDays }} 天</span>
          </div>
          <h1>{{ detail.item.itemName }}</h1>
          <p class="applicable" v-if="detail.item.applicableDesc">
            <strong>适用对象：</strong>{{ detail.item.applicableDesc }}
          </p>
        </div>
        <div class="head-actions">
          <button class="ghost-btn" @click="askAssistant">咨询 AI 助手</button>
          <button class="primary-btn" @click="startApply">开始申请</button>
        </div>
      </div>

      <div class="detail-grid">
        <div class="card pane">
          <h2>办理步骤</h2>
          <ol class="steps">
            <li v-for="step in detail.steps" :key="step.id">
              <div class="step-no">{{ step.stepNo }}</div>
              <div class="step-body">
                <div class="step-name">
                  {{ step.stepName }}
                  <span class="pill">{{ step.handleMode === 1 ? '线上' : '线下' }}</span>
                  <span class="pill" v-if="step.duration">{{ step.duration }}</span>
                </div>
                <p v-if="step.description">{{ step.description }}</p>
              </div>
            </li>
            <li v-if="!detail.steps.length" class="empty-line">该事项暂未配置办理步骤。</li>
          </ol>
        </div>

        <div class="card pane">
          <h2>材料清单（{{ detail.materials.length }} 项）</h2>
          <ul class="materials">
            <li v-for="material in detail.materials" :key="material.id">
              <div class="material-head">
                <div class="material-name">
                  {{ material.materialName }}
                  <span class="pill" :class="{ 'pill--ok': material.required === 1 }">
                    {{ material.required === 1 ? '必需' : '视情况' }}
                  </span>
                  <span v-if="material.offlinePaper === 1" class="pill">需线下提交纸质版</span>
                  <span v-if="material.needUpload === 1" class="pill">需上传附件</span>
                </div>
                <button
                  v-if="canDownloadApplyForm(material)"
                  type="button"
                  class="download-btn"
                  @click="downloadApplyForm(material)"
                >
                  下载申请表
                </button>
              </div>
              <div class="material-meta">
                {{ material.copies }} 份
                <template v-if="material.obtainWay"> · {{ material.obtainWay }}</template>
                <template v-if="material.needSeal === 1"> · 需盖章</template>
              </div>
            </li>
            <li v-if="!detail.materials.length" class="empty-line">该事项暂未配置材料要求。</li>
          </ul>

          <h2 class="cond-title">适用条件</h2>
          <ul class="conditions">
            <li v-for="condition in detail.conditions" :key="condition.id">
              <span class="cond-text">{{ conditionText(condition) }}</span>
              <span v-if="condition.description" class="cond-desc">{{ condition.description }}</span>
            </li>
            <li v-if="!detail.conditions.length" class="empty-line">未配置资格条件。</li>
          </ul>
        </div>
      </div>
    </template>

    <el-empty v-else-if="!loading" description="未找到该事项">
      <el-button @click="router.replace('/hall')">返回办事大厅</el-button>
    </el-empty>
  </section>
</template>

<style scoped>
.detail-head {
  margin-top: 18px;
  padding: 22px 24px;
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 16px;
}

.head-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.head-main h1 {
  margin-top: 10px;
  font-size: 24px;
  letter-spacing: -0.02em;
}

.head-main .sub {
  margin-top: 6px;
  color: var(--text-2);
  font-size: 13.5px;
  max-width: 640px;
}

.applicable {
  margin-top: 8px;
  font-size: 12.5px;
  color: var(--text-2);
}

.head-actions {
  display: flex;
  align-items: flex-end;
  gap: 10px;
}

.primary-btn {
  border: 0;
  border-radius: 12px;
  background: var(--accent);
  color: #fff;
  padding: 10px 20px;
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;
}

.ghost-btn {
  border: 1px solid var(--sep-strong);
  border-radius: 12px;
  background: var(--surface);
  color: var(--text);
  padding: 10px 18px;
  font-size: 13.5px;
  cursor: pointer;
}

.ghost-btn:hover {
  border-color: var(--accent);
  color: var(--accent);
}

.detail-grid {
  margin-top: 16px;
  display: grid;
  grid-template-columns: 1.2fr 1fr;
  gap: 16px;
}

@media (max-width: 1020px) {
  .detail-grid {
    grid-template-columns: 1fr;
  }
}

.pane {
  padding: 20px 22px;
}

.pane h2 {
  font-size: 16px;
  font-weight: 650;
}

.steps {
  margin-top: 14px;
  list-style: none;
  padding: 0;
  display: grid;
  gap: 14px;
}

.steps li {
  display: flex;
  gap: 12px;
}

.step-no {
  flex: none;
  width: 28px;
  height: 28px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  background: var(--accent-soft);
  color: var(--accent);
  font-weight: 700;
  font-size: 13px;
}

.step-name {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 600;
}

.step-body p {
  margin-top: 4px;
  font-size: 12.5px;
  color: var(--text-2);
  line-height: 1.55;
}

.materials,
.conditions {
  margin-top: 12px;
  list-style: none;
  padding: 0;
  display: grid;
  gap: 10px;
}

.materials li {
  border: 1px solid var(--sep);
  border-radius: 10px;
  padding: 10px 12px;
}

.material-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.download-btn {
  border: 1px solid var(--accent);
  background: var(--accent-soft);
  color: var(--accent);
  border-radius: 8px;
  padding: 4px 12px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
}

.download-btn:hover {
  opacity: 0.85;
}

.material-name {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13.5px;
  font-weight: 600;
}

.material-meta {
  margin-top: 4px;
  font-size: 12px;
  color: var(--text-2);
}

.cond-title {
  margin-top: 20px;
}

.conditions li {
  display: grid;
  gap: 3px;
  padding: 8px 12px;
  border-left: 3px solid var(--accent-soft);
  background: var(--surface-2, rgba(0, 0, 0, 0.02));
  border-radius: 0 8px 8px 0;
}

.cond-text {
  font-size: 13px;
  font-weight: 600;
}

.cond-desc {
  font-size: 12px;
  color: var(--text-2);
}

.empty-line {
  font-size: 12.5px;
  color: var(--text-3);
}
</style>
