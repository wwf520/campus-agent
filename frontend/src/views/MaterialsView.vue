<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { exportChecklistFile, fetchChecklist, type MaterialChecklistResult } from '@/api/biz'
import { downloadBlob } from '@/utils/download'

const route = useRoute()
const router = useRouter()
const checklist = ref<MaterialChecklistResult | null>(null)
const loading = ref(false)
const checked = reactive<Record<number, boolean>>({})
const itemId = computed(() => Number(route.query.itemId) || 0)
const sessionId = computed(() => Number(route.query.sessionId) || 0)

function storageKey() {
  return `checklist:${itemId.value}`
}

function loadChecked() {
  try {
    const raw = localStorage.getItem(storageKey())
    const parsed = raw ? (JSON.parse(raw) as Record<string, boolean>) : {}
    Object.keys(parsed).forEach((key) => {
      checked[Number(key)] = parsed[key]
    })
  } catch {
    // 忽略损坏的本地勾选状态
  }
}

function persistChecked() {
  const plain: Record<string, boolean> = {}
  Object.keys(checked).forEach((key) => {
    plain[key] = checked[Number(key)]
  })
  localStorage.setItem(storageKey(), JSON.stringify(plain))
}

async function load() {
  if (!itemId.value) {
    return
  }
  loading.value = true
  try {
    const response = await fetchChecklist(itemId.value)
    checklist.value = response.data.data
    loadChecked()
    response.data.data.items.forEach((item) => {
      if (item.autoCollected) {
        checked[item.materialId] = true
      }
    })
  } finally {
    loading.value = false
  }
}

const effectiveDone = computed(() => {
  if (!checklist.value) {
    return 0
  }
  return checklist.value.items.filter((item) => item.required && checked[item.materialId]).length
})

const progressPercent = computed(() => {
  const total = checklist.value?.requiredTotal || 0
  if (!total) {
    return 100
  }
  return Math.round((effectiveDone.value / total) * 100)
})

const circumference = 2 * Math.PI * 52
const ringOffset = computed(() => circumference * (1 - progressPercent.value / 100))

function toggle(itemIdValue: number, value: boolean) {
  checked[itemIdValue] = value
  persistChecked()
}

function printChecklist() {
  window.print()
}

function backToDetail() {
  router.push({ path: '/process-detail', query: { id: String(itemId.value) } })
}

function toForm() {
  router.push({
    path: '/form',
    query: {
      itemId: String(itemId.value),
      ...(sessionId.value ? { sessionId: String(sessionId.value) } : {})
    }
  })
}

async function exportChecklist(format: 'docx' | 'pdf') {
  const response = await exportChecklistFile(itemId.value, format)
  downloadBlob(response.data as Blob, `${checklist.value?.itemName || '材料清单'} 材料清单.${format}`)
  ElMessage.success('导出已开始下载')
}

watch(itemId, load)
onMounted(load)
</script>

<template>
  <section v-loading="loading">
<template v-if="checklist">
      <div class="card head-card">
        <div class="head-info">
          <h2>{{ checklist.itemName }}</h2>
          <div class="profile-chips">
            <span v-if="checklist.profile.grade" class="pill">{{ checklist.profile.grade }} 级</span>
            <span v-if="checklist.profile.major" class="pill">{{ checklist.profile.major }}</span>
            <span v-if="checklist.profile.college" class="pill">{{ checklist.profile.college }}</span>
            <span v-if="checklist.profile.enrollmentStatus" class="pill">{{ checklist.profile.enrollmentStatus }}</span>
            <span v-if="checklist.profile.difficultyLevel" class="pill pill--ok">
              认定：{{ checklist.profile.difficultyLevel }}
            </span>
          </div>
          <p class="head-note">
            共 {{ checklist.requiredTotal }} 项必需材料，系统自动归集 {{ checklist.autoCollected }} 项，
            仍需准备 {{ checklist.todo }} 项。
          </p>
        </div>
        <div class="ring-box">
          <svg class="ring" viewBox="0 0 120 120">
            <circle class="ring-bg" cx="60" cy="60" r="52" />
            <circle
              class="ring-fg"
              cx="60"
              cy="60"
              r="52"
              :stroke-dasharray="circumference"
              :stroke-dashoffset="ringOffset"
            />
          </svg>
          <div class="ring-label">
            <strong>{{ progressPercent }}%</strong>
            <span>{{ effectiveDone }}/{{ checklist.requiredTotal }}</span>
          </div>
        </div>
      </div>

      <div class="card list-card">
        <ul class="checklist">
          <li
            v-for="item in checklist.items"
            :key="item.materialId"
            class="check-item"
            :class="{ 'is-auto': item.autoCollected, 'is-done': checked[item.materialId] }"
          >
            <el-checkbox
              :model-value="checked[item.materialId] === true"
              :disabled="item.autoCollected"
              @update:model-value="(value: boolean) => toggle(item.materialId, value)"
            />
            <div class="check-body">
              <div class="check-title">
                {{ item.name }}
                <span v-if="item.autoCollected" class="pill pill--ok">已归集 · 免提交</span>
                <span v-else-if="item.required" class="pill pill--accent">待准备</span>
                <span v-else class="pill">视情况</span>
                <span v-if="item.offlinePaper" class="pill">需线下提交纸质版</span>
                <span v-if="item.needUpload" class="pill">需上传附件</span>
                <span v-if="item.needSeal" class="pill">需盖章</span>
              </div>
              <div class="check-meta">
                {{ item.copies }} 份
                <template v-if="item.obtainWay"> · {{ item.obtainWay }}</template>
                <template v-if="item.source"> · 来源：{{ item.source }}</template>
              </div>
              <p v-if="item.note" class="check-note">{{ item.note }}</p>
            </div>
          </li>
        </ul>

        <div class="actions no-print">
          <el-button @click="backToDetail">返回事项详情</el-button>
          <el-button @click="printChecklist">打印清单</el-button>
          <el-button @click="exportChecklist('docx')">导出 Word</el-button>
          <el-button @click="exportChecklist('pdf')">导出 PDF</el-button>
          <el-button type="primary" @click="toForm">去填写申请表</el-button>
        </div>
      </div>

      <p class="print-foot">智办校园 · 材料清单（{{ checklist.itemName }}） · 生成于 {{ new Date().toLocaleDateString() }}</p>
    </template>

    <el-empty v-else-if="!loading" description="缺少事项参数">
      <el-button @click="router.replace('/hall')">返回办事大厅</el-button>
    </el-empty>
  </section>
</template>

<style scoped>
.head-card {
  margin-top: 18px;
  padding: 20px 24px;
  display: flex;
  justify-content: space-between;
  gap: 20px;
  align-items: center;
}

.head-info h2 {
  font-size: 20px;
}

.profile-chips {
  margin-top: 10px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.head-note {
  margin-top: 10px;
  font-size: 12.5px;
  color: var(--text-2);
}

.ring-box {
  position: relative;
  width: 120px;
  height: 120px;
  flex: none;
}

.ring {
  width: 120px;
  height: 120px;
  transform: rotate(-90deg);
}

.ring-bg {
  fill: none;
  stroke: var(--sep);
  stroke-width: 10;
}

.ring-fg {
  fill: none;
  stroke: var(--accent);
  stroke-width: 10;
  stroke-linecap: round;
  transition: stroke-dashoffset 0.3s;
}

.ring-label {
  position: absolute;
  inset: 0;
  display: grid;
  place-content: center;
  text-align: center;
}

.ring-label strong {
  font-size: 22px;
  letter-spacing: -0.02em;
}

.ring-label span {
  font-size: 11px;
  color: var(--text-3);
}

.list-card {
  margin-top: 16px;
  padding: 10px 20px 20px;
}

.checklist {
  list-style: none;
  margin: 0;
  padding: 0;
}

.check-item {
  display: flex;
  gap: 12px;
  padding: 14px 2px;
  border-bottom: 1px solid var(--sep);
}

.check-item:last-child {
  border-bottom: 0;
}

.check-item.is-done .check-title {
  color: var(--text-2);
}

.check-body {
  flex: 1;
  min-width: 0;
}

.check-title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 600;
}

.check-meta {
  margin-top: 4px;
  font-size: 12px;
  color: var(--text-2);
}

.check-note {
  margin-top: 4px;
  font-size: 12px;
  color: var(--text-3);
  line-height: 1.5;
}

.actions {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.print-foot {
  display: none;
}

@media print {
  .page-head,
  .actions {
    display: none !important;
  }

  .head-card,
  .list-card {
    box-shadow: none !important;
    border: 1px solid #ddd !important;
  }

  .print-foot {
    display: block;
    margin-top: 14px;
    font-size: 11px;
    color: #666;
  }
}
</style>
