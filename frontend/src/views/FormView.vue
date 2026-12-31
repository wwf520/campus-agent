<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  clearFormDraft,
  deleteMaterialAttachment,
  exportFormFile,
  fetchChecklist,
  fetchFormDraft,
  fetchFormDefinition,
  submitApplication,
  uploadMaterialAttachment,
  type FormDefinition,
  type FormDraft,
  type FormField,
  type MaterialAttachmentInfo,
  type MaterialChecklistItem,
  type MaterialChecklistResult
} from '@/api/biz'
import { downloadBlob } from '@/utils/download'

const route = useRoute()
const router = useRouter()
const definition = ref<FormDefinition | null>(null)
const loading = ref(false)
const values = reactive<Record<string, string>>({})
const errors = reactive<Record<string, string>>({})
const itemId = computed(() => Number(route.query.itemId) || 0)
const sessionId = computed(() => Number(route.query.sessionId) || 0)

const chatDraft = ref<FormDraft | null>(null)
const chatFilledKeys = ref<string[]>([])
const checklist = ref<MaterialChecklistResult | null>(null)
const materialChecked = reactive<Record<number, boolean>>({})
const materialUploads = reactive<Record<number, MaterialAttachmentInfo | undefined>>({})
const uploadingId = ref<number | null>(null)
const submitting = ref(false)

function draftKey() {
  return `form:${itemId.value}`
}

function checklistStorageKey() {
  return `checklist:${itemId.value}`
}

function loadDraft(): Record<string, string> {
  try {
    const raw = localStorage.getItem(draftKey())
    return raw ? (JSON.parse(raw) as Record<string, string>) : {}
  } catch {
    return {}
  }
}

function readChecklistChecked(): Record<number, boolean> {
  try {
    const raw = localStorage.getItem(checklistStorageKey())
    const parsed = raw ? (JSON.parse(raw) as Record<string, boolean>) : {}
    const result: Record<number, boolean> = {}
    Object.keys(parsed).forEach((key) => {
      result[Number(key)] = !!parsed[key]
    })
    return result
  } catch {
    return {}
  }
}

function persistChecked() {
  const plain: Record<string, boolean> = {}
  Object.keys(materialChecked).forEach((key) => {
    plain[key] = materialChecked[Number(key)]
  })
  localStorage.setItem(checklistStorageKey(), JSON.stringify(plain))
}

async function loadChecklist(convDraft: FormDraft | null) {
  try {
    const response = await fetchChecklist(itemId.value)
    checklist.value = response.data.data
    const stored = readChecklistChecked()
    const declared = new Set(convDraft?.providedMaterials || [])
    response.data.data.items.forEach((material) => {
      if (material.autoCollected) {
        materialChecked[material.materialId] = true
      } else if (stored[material.materialId] !== undefined) {
        materialChecked[material.materialId] = stored[material.materialId]
      } else {
        materialChecked[material.materialId] = declared.has(material.name)
      }
    })
    persistChecked()
  } catch {
    checklist.value = null
  }
}

async function load() {
  if (!itemId.value) {
    return
  }
  loading.value = true
  try {
    const response = await fetchFormDefinition(itemId.value)
    definition.value = response.data.data
    let convDraft: FormDraft | null = null
    if (sessionId.value) {
      try {
        const draftResponse = await fetchFormDraft(itemId.value, sessionId.value)
        convDraft = draftResponse.data.data || null
      } catch {
        convDraft = null
      }
    }
    chatDraft.value = convDraft
    chatFilledKeys.value = convDraft?.chatFilledKeys || []
    const draft = loadDraft()
    response.data.data.fields.forEach((field) => {
      const prefill = field.prefillValue ?? ''
      if (field.readonly) {
        values[field.key] = String(prefill)
        return
      }
      const convValue = convDraft?.values?.[field.key]
      values[field.key] = String(convValue ?? draft[field.key] ?? prefill ?? '')
    })
    await loadChecklist(convDraft)
  } finally {
    loading.value = false
  }
}

const requiredMaterials = computed(() => (checklist.value?.items || []).filter((item) => item.required))
const displayMaterials = computed(() =>
  (checklist.value?.items || []).filter((item) => item.required || item.needUpload)
)

function materialReady(item: MaterialChecklistItem) {
  if (item.autoCollected) {
    return true
  }
  if (item.needUpload) {
    return !!materialUploads[item.materialId]
  }
  return materialChecked[item.materialId] === true
}

const materialDone = computed(
  () => requiredMaterials.value.filter((item) => materialReady(item)).length
)
const materialsReady = computed(() =>
  requiredMaterials.value.every((item) => materialReady(item))
)
const missingMaterials = computed(() =>
  requiredMaterials.value.filter((item) => !materialReady(item)).map((item) => item.name)
)

function toggleMaterial(materialId: number, value: boolean) {
  materialChecked[materialId] = value
  persistChecked()
}

function providedMaterialNames() {
  return displayMaterials.value
    .filter((item) => item.autoCollected || materialReady(item) || materialChecked[item.materialId])
    .map((item) => item.name)
}

const ALLOWED_EXT = ['pdf', 'jpg', 'jpeg', 'png', 'doc', 'docx']

function formatSize(size?: number | null) {
  if (!size) {
    return '0 KB'
  }
  if (size < 1024 * 1024) {
    return `${Math.max(1, Math.round(size / 1024))} KB`
  }
  return `${(size / 1024 / 1024).toFixed(1)} MB`
}

async function onMaterialFile(material: MaterialChecklistItem, event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) {
    return
  }
  const ext = file.name.includes('.') ? file.name.split('.').pop()!.toLowerCase() : ''
  if (!ALLOWED_EXT.includes(ext)) {
    ElMessage.warning('仅支持上传 PDF、图片（jpg/png）或 Word（doc/docx）格式')
    return
  }
  if (file.size > 10 * 1024 * 1024) {
    ElMessage.warning('单个文件不能超过 10MB')
    return
  }
  uploadingId.value = material.materialId
  try {
    const previous = materialUploads[material.materialId]
    const response = await uploadMaterialAttachment(itemId.value, material.materialId, file)
    materialUploads[material.materialId] = response.data.data
    if (previous) {
      try {
        await deleteMaterialAttachment(previous.attachmentId)
      } catch {
        // 旧附件清理失败不影响新附件
      }
    }
    ElMessage.success(`已上传《${material.name}》`)
  } finally {
    uploadingId.value = null
  }
}

async function removeMaterialFile(material: MaterialChecklistItem) {
  const current = materialUploads[material.materialId]
  if (!current) {
    return
  }
  try {
    await deleteMaterialAttachment(current.attachmentId)
  } catch {
    return
  }
  delete materialUploads[material.materialId]
  ElMessage.success('已移除附件')
}

function validate(): boolean {
  let ok = true
  Object.keys(errors).forEach((key) => delete errors[key])
  definition.value?.fields.forEach((field) => {
    if (!field.required || field.readonly) {
      return
    }
    const value = (values[field.key] || '').trim()
    if (!value) {
      errors[field.key] = `请填写${field.label}`
      ok = false
      return
    }
    if (field.type === 'phonenum' && !/^1\d{10}$/.test(value)) {
      errors[field.key] = '请输入 11 位手机号'
      ok = false
    }
    if (field.key === 'reason' && value.length < 10) {
      errors[field.key] = '请至少填写 10 个字'
      ok = false
    }
  })
  return ok
}

function saveDraft(silent = false) {
  const plain: Record<string, string> = {}
  definition.value?.fields.forEach((field) => {
    if (!field.readonly) {
      plain[field.key] = values[field.key] || ''
    }
  })
  localStorage.setItem(draftKey(), JSON.stringify(plain))
  if (!silent) {
    ElMessage.success('草稿已保存到本机')
  }
}

function escapeHtml(text: string) {
  return text.replace(/[&<>"']/g, (char) => {
    const map: Record<string, string> = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }
    return map[char]
  })
}

function confirmHtml(plain: Record<string, string>) {
  const rows = (definition.value?.fields || [])
    .map((field) => {
      const value = (plain[field.key] || '—').slice(0, 90)
      return `<tr><td style="padding:4px 12px 4px 0;color:#7a889c;white-space:nowrap;vertical-align:top">${escapeHtml(field.label)}</td><td style="padding:4px 0;color:#1c2b3a;word-break:break-all">${escapeHtml(value)}</td></tr>`
    })
    .join('')
  const materialLine = requiredMaterials.value.length
    ? `<div style="margin-top:8px;color:#7a889c;font-size:12px">必需材料 ${requiredMaterials.value.length} 项 · ${materialDone.value} 项已备齐</div>`
    : ''
  return `<div style="max-height:320px;overflow:auto"><div style="font-weight:600;margin-bottom:6px">${escapeHtml(definition.value?.itemName || '')} · 请核对以下内容</div><table style="font-size:13px;line-height:1.6;border-collapse:collapse">${rows}</table>${materialLine}<div style="margin-top:8px;color:#7a889c;font-size:12px">确认提交后进入审批流程，信息不可直接修改。</div></div>`
}

async function submit() {
  if (!validate()) {
    ElMessage.warning('请先补全必填项')
    return
  }
  if (requiredMaterials.value.length && !materialsReady.value) {
    ElMessage.warning(`还有必需材料未完成：${missingMaterials.value.join('、')}`)
    return
  }
  const plain: Record<string, string> = {}
  definition.value?.fields.forEach((field) => {
    plain[field.key] = values[field.key] || ''
  })
  try {
    await ElMessageBox.confirm(confirmHtml(plain), '提交前确认', {
      dangerouslyUseHTMLString: true,
      confirmButtonText: '确认提交',
      cancelButtonText: '返回修改',
      type: 'info'
    })
  } catch {
    return
  }
  submitting.value = true
  try {
    const attachments = displayMaterials.value
      .filter((item) => materialUploads[item.materialId])
      .map((item) => ({
        materialId: item.materialId,
        attachmentId: materialUploads[item.materialId]!.attachmentId
      }))
    const response = await submitApplication(itemId.value, plain, {
      providedMaterials: providedMaterialNames(),
      attachments,
      sessionId: sessionId.value || undefined
    })
    const result = response.data.data
    if (result.duplicate) {
      ElMessage.warning(result.message)
      return
    }
    localStorage.removeItem(draftKey())
    if (sessionId.value) {
      try {
        await clearFormDraft(itemId.value, sessionId.value)
      } catch {
        // 草稿清理失败不影响已成功的提交
      }
      chatDraft.value = null
      chatFilledKeys.value = []
    }
    ElMessageBox.alert(
      `办件编号：${result.appNo}\n当前状态：${result.statusText}\n预计办结：${result.deadlineDate || '—'}`,
      '提交成功',
      { confirmButtonText: '知道了' }
    )
  } finally {
    submitting.value = false
  }
}

function backToMaterials() {
  router.push({ path: '/materials', query: { itemId: String(itemId.value), sessionId: sessionId.value || undefined } })
}

async function exportFile(format: 'docx' | 'pdf') {
  if (!definition.value) {
    return
  }
  const plain: Record<string, string> = {}
  definition.value.fields.forEach((field) => {
    plain[field.key] = values[field.key] || ''
  })
  saveDraft(true)
  const response = await exportFormFile(itemId.value, plain, format)
  downloadBlob(response.data as Blob, `${definition.value.itemName} 申请表.${format}`)
  ElMessage.success('导出已开始下载')
}

function isSelect(field: FormField) {
  return field.type === 'select'
}

watch(itemId, load)
onMounted(load)
</script>

<template>
  <section v-loading="loading">
    <template v-if="definition">
      <div class="card form-head">
        <div>
          <h2>{{ definition.itemName }}</h2>
        </div>
        <div class="head-pills">
          <span v-if="chatDraft" class="pill pill--accent">对话草稿已带入 {{ chatDraft.fieldCount }} 项</span>
          <span class="pill pill--ok">已预填 {{ definition.prefilledCount }} 项</span>
        </div>
      </div>

      <div class="card form-card">
        <div v-if="chatDraft" class="draft-banner">
          <span class="pill pill--accent">对话填充字段：{{ chatFilledKeys.length }} 项</span>
          <span v-if="chatDraft.missingCount" class="pill">
            对话中尚缺 {{ chatDraft.missingCount }} 项：{{ (chatDraft.missingFields || []).join('、') }}
          </span>
          <span v-else class="pill pill--ok">对话草稿信息已齐全，请核对后提交</span>
        </div>

        <el-form label-position="top">
          <div class="form-grid">
            <el-form-item
              v-for="field in definition.fields"
              :key="field.key"
              :label="field.label"
              :class="{ 'span-2': field.type === 'textarea' }"
              :error="errors[field.key]"
            >
              <div class="field-wrap">
                <el-input
                  v-if="field.type !== 'textarea' && field.type !== 'date' && !isSelect(field)"
                  v-model="values[field.key]"
                  :disabled="field.readonly"
                  :placeholder="field.placeholder || ''"
                />
                <el-date-picker
                  v-else-if="field.type === 'date'"
                  v-model="values[field.key]"
                  type="date"
                  value-format="YYYY-MM-DD"
                  style="width: 100%"
                  :disabled="field.readonly"
                  :placeholder="field.placeholder || '请选择日期'"
                />
                <el-input
                  v-else-if="field.type === 'textarea'"
                  v-model="values[field.key]"
                  type="textarea"
                  :rows="3"
                  :disabled="field.readonly"
                  :placeholder="field.placeholder || ''"
                />
                <el-select
                  v-else
                  v-model="values[field.key]"
                  style="width: 100%"
                  :disabled="field.readonly"
                  :placeholder="field.placeholder || '请选择'"
                >
                  <el-option v-for="option in field.options" :key="option" :label="option" :value="option" />
                </el-select>
                <span v-if="field.readonly" class="prefill-badge">档案预填</span>
                <span v-else-if="chatFilledKeys.includes(field.key)" class="chat-badge">对话填充</span>
              </div>
            </el-form-item>
          </div>
        </el-form>

        <div v-if="displayMaterials.length" class="material-confirm">
          <div class="mc-head">
            <strong>材料准备确认</strong>
            <span class="pill" :class="{ 'pill--ok': materialsReady }">
              必填 {{ requiredMaterials.length }} 项 · 已备 {{ materialDone }} 项
            </span>
          </div>
          <div v-for="material in displayMaterials" :key="material.materialId" class="mc-row">
            <template v-if="material.needUpload && !material.autoCollected">
              <span class="mc-name">{{ material.name }}</span>
              <span v-if="!material.required" class="pill">选交</span>
              <span v-if="materialUploads[material.materialId]" class="pill pill--ok">已上传</span>
              <span v-else-if="material.required" class="pill pill--accent">待上传</span>
              <span v-else class="pill">未上传</span>
              <span class="pill">需上传附件</span>
              <span v-if="material.offlinePaper" class="pill">需线下提交纸质版</span>
              <span v-if="materialUploads[material.materialId]" class="mc-file-name">
                {{ materialUploads[material.materialId]?.fileName }}（{{ formatSize(materialUploads[material.materialId]?.fileSize) }}）
              </span>
              <span class="mc-upload-actions">
                <input
                  :id="`mc-file-${material.materialId}`"
                  class="mc-file-input"
                  type="file"
                  accept=".pdf,.jpg,.jpeg,.png,.doc,.docx"
                  @change="(event) => onMaterialFile(material, event)"
                />
                <label
                  :for="`mc-file-${material.materialId}`"
                  class="mc-upload-btn"
                  :class="{ 'is-busy': uploadingId === material.materialId }"
                >
                  {{
                    uploadingId === material.materialId
                      ? '上传中…'
                      : materialUploads[material.materialId]
                        ? '重新上传'
                        : '上传文件'
                  }}
                </label>
                <button
                  v-if="materialUploads[material.materialId]"
                  type="button"
                  class="mc-remove-btn"
                  @click="removeMaterialFile(material)"
                >
                  移除
                </button>
              </span>
            </template>
            <template v-else>
              <el-checkbox
                :model-value="material.autoCollected || materialChecked[material.materialId] === true"
                :disabled="material.autoCollected"
                @update:model-value="(value: boolean) => toggleMaterial(material.materialId, value)"
              >
                {{ material.name }}
              </el-checkbox>
              <span v-if="material.autoCollected" class="pill pill--ok">已归集 · 免提交</span>
              <span v-else-if="materialChecked[material.materialId]" class="pill pill--ok">已备齐</span>
              <span v-else class="pill pill--accent">待确认</span>
              <span v-if="!material.required" class="pill">选交</span>
              <span v-if="material.needUpload" class="pill">需上传附件</span>
              <span v-if="material.offlinePaper" class="pill">需线下提交纸质版</span>
            </template>
          </div>
          <p class="mc-note">
            标注“需上传附件”的材料请在此上传 PDF/图片/Word（≤10MB）；标注“需线下提交纸质版”的材料请准备纸质件交给辅导员，由辅导员在审批页确认是否已提交；必需材料未完成将无法提交。
          </p>
        </div>

        <div class="form-actions">
          <el-button @click="backToMaterials">返回材料清单</el-button>
          <el-button @click="saveDraft()">保存草稿</el-button>
          <el-button @click="exportFile('docx')">导出 Word</el-button>
          <el-button @click="exportFile('pdf')">导出 PDF</el-button>
          <el-button type="primary" :loading="submitting" @click="submit">提交申请</el-button>
        </div>
      </div>
    </template>

    <el-empty v-else-if="!loading" description="缺少事项参数">
      <el-button @click="router.replace('/hall')">返回办事大厅</el-button>
    </el-empty>
  </section>
</template>

<style scoped>
.form-head {
  margin-top: 18px;
  padding: 18px 22px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.form-head h2 {
  font-size: 18px;
}

.head-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.form-card {
  margin-top: 16px;
  padding: 20px 22px;
}

.draft-banner {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 14px;
  padding: 10px 12px;
  border-radius: 12px;
  background: var(--surface-sunken, #f4f7fb);
}

.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 4px 22px;
}

.span-2 {
  grid-column: span 2;
}

.field-wrap {
  position: relative;
  width: 100%;
}

.prefill-badge,
.chat-badge {
  position: absolute;
  top: -22px;
  right: 2px;
  font-size: 10.5px;
  border-radius: 999px;
  padding: 1px 8px;
}

.prefill-badge {
  color: var(--accent);
  background: var(--accent-soft);
}

.chat-badge {
  color: #9a5b00;
  background: rgba(255, 159, 10, 0.18);
}

.material-confirm {
  margin-top: 6px;
  padding: 14px 16px 10px;
  border-radius: 12px;
  background: var(--surface-sunken, #f4f7fb);
}

.mc-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 6px;
  font-size: 14px;
}

.mc-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  padding: 5px 0;
}

.mc-name {
  font-size: 14px;
  font-weight: 500;
}

.mc-file-name {
  font-size: 12px;
  color: var(--text-2);
}

.mc-upload-actions {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.mc-file-input {
  display: none;
}

.mc-upload-btn {
  display: inline-flex;
  align-items: center;
  padding: 3px 10px;
  border-radius: 8px;
  border: 1px solid var(--accent);
  color: var(--accent);
  background: var(--accent-soft);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  transition: opacity 0.15s;
}

.mc-upload-btn:hover {
  opacity: 0.85;
}

.mc-upload-btn.is-busy {
  opacity: 0.6;
  pointer-events: none;
}

.mc-remove-btn {
  border: 0;
  background: none;
  color: var(--text-2);
  font-size: 12px;
  cursor: pointer;
  padding: 2px 4px;
}

.mc-remove-btn:hover {
  color: #d70015;
}

.mc-note {
  margin: 6px 0 0;
  font-size: 12px;
  color: var(--text-3);
}

.form-actions {
  margin-top: 10px;
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

@media (max-width: 860px) {
  .form-grid {
    grid-template-columns: 1fr;
  }

  .span-2 {
    grid-column: auto;
  }
}
</style>
