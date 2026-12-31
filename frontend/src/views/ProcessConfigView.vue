<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createCondition,
  createItem,
  createMaterial,
  createStep,
  deleteCondition,
  deleteItem,
  deleteMaterial,
  deleteStep,
  fetchCategories,
  fetchCompleteness,
  fetchItemDetail,
  fetchItemTemplate,
  uploadItemTemplate,
  deleteItemTemplate,
  fetchItems,
  updateCondition,
  updateItem,
  updateMaterial,
  updateStep,
  type BizCategory,
  type BizCompleteness,
  type BizCondition,
  type BizItemDetail,
  type BizItemMaterial,
  type BizItemRow,
  type BizItemStep,
  type DocxTemplateInfo
} from '@/api/biz'
import { fetchAdminOrgs, fetchAdminRoles, fetchAdminUsers, type AdminOrg, type AdminRole, type AdminUserRow } from '@/api/admin'

const orgs = ref<AdminOrg[]>([])
const roles = ref<AdminRole[]>([])
const userOptions = ref<AdminUserRow[]>([])

async function loadHandlerOptions() {
  try {
    const [orgRes, roleRes, userRes] = await Promise.all([
      fetchAdminOrgs(),
      fetchAdminRoles(),
      fetchAdminUsers({ page: 1, size: 50 })
    ])
    orgs.value = orgRes.data.data || []
    roles.value = (roleRes.data.data || []).filter((role) => role.status === 1)
    userOptions.value = (userRes.data.data?.records || []).filter((user) => user.status === 1)
  } catch {
    // 加载失败时下拉为空，由提交校验兜底提示
  }
}

function orgName(orgId?: number | null) {
  if (orgId == null) return ''
  return orgs.value.find((org) => org.id === orgId)?.orgName || `部门#${orgId}`
}

function stepTypeText(row: BizItemStep) {
  const type = row.stepType ?? 2
  return type === 1 ? '发起' : type === 3 ? '系统自动' : '审批'
}

function stepHandlerText(row: BizItemStep) {
  const stepType = row.stepType ?? 2
  if (stepType === 1) return '—（提交人发起）'
  if (stepType === 3) return '系统自动'
  const handlerType = row.handlerType ?? (row.handlerOrgId ? 1 : 4)
  if (handlerType === 1) return row.handlerOrgId ? orgName(row.handlerOrgId) : '未配置部门'
  if (handlerType === 2) {
    const role = roles.value.find((item) => item.id === row.handlerRoleId)
    const base = role ? `角色：${role.roleName}` : '未配置角色'
    return row.handlerOrgId ? `${base}（${orgName(row.handlerOrgId)}）` : base
  }
  if (handlerType === 3) {
    const user = userOptions.value.find((item) => item.id === row.handlerUserId)
    return user ? `成员：${user.realName}` : '未配置成员'
  }
  if (handlerType === 4) return '申请人辅导员'
  return '系统自动'
}

const categories = ref<BizCategory[]>([])
const items = ref<BizItemRow[]>([])
const total = ref(0)
const loading = ref(false)
const detailLoading = ref(false)
const selected = ref<BizItemDetail | null>(null)
const completeness = ref<BizCompleteness | null>(null)
const templateInfo = ref<DocxTemplateInfo | null>(null)
const templateUploading = ref(false)
const templateInput = ref<HTMLInputElement>()
const activeTab = ref('basic')
const filters = reactive({
  keyword: '',
  categoryId: null as number | null,
  status: null as number | null,
  academicYear: '2025-2026',
  page: 1,
  size: 8
})
const basicForm = reactive<Record<string, any>>({})

const ACADEMIC_YEARS = ['2025-2026', '2026-2027']
const CONDITION_TYPES = [
  { value: 'grade', label: '年级' },
  { value: 'college', label: '学院' },
  { value: 'difficultyLevel', label: '困难等级' },
  { value: 'studentStatus', label: '学籍状态' },
  { value: 'leaveType', label: '请假类型' },
  { value: 'timeRange', label: '起止时间' }
]
const OPERATORS = [
  { value: 'eq', label: '等于' },
  { value: 'neq', label: '不等于' },
  { value: 'in', label: '属于（多值）' },
  { value: 'gte', label: '不低于' },
  { value: 'lte', label: '不高于' },
  { value: 'exists', label: '需已具备' }
]

async function loadCategories() {
  const response = await fetchCategories()
  categories.value = response.data.data
}

async function loadItems() {
  loading.value = true
  try {
    const response = await fetchItems({
      page: filters.page,
      size: filters.size,
      keyword: filters.keyword || undefined,
      categoryId: filters.categoryId ?? undefined,
      status: filters.status ?? undefined
    })
    items.value = response.data.data.records
    total.value = response.data.data.total
  } finally {
    loading.value = false
  }
}

async function selectItem(row: BizItemRow) {
  detailLoading.value = true
  try {
    const response = await fetchItemDetail(row.id)
    selected.value = response.data.data
    Object.assign(basicForm, response.data.data.item)
    const check = await fetchCompleteness(row.id)
    completeness.value = check.data.data
    await loadTemplate(row.id)
  } finally {
    detailLoading.value = false
  }
}

async function loadTemplate(itemId: number) {
  try {
    const response = await fetchItemTemplate(itemId)
    templateInfo.value = response.data.data
  } catch {
    templateInfo.value = null
  }
}

function pickTemplate() {
  templateInput.value?.click()
}

async function onTemplatePicked(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file || !selected.value) {
    return
  }
  templateUploading.value = true
  try {
    const response = await uploadItemTemplate(selected.value.item.id, file)
    ElMessage.success(`已解析 ${response.data.data.fieldCount} 个填写字段，学生填表后可按此模板导出`)
    await loadTemplate(selected.value.item.id)
  } finally {
    templateUploading.value = false
  }
}

async function removeTemplate() {
  if (!selected.value) {
    return
  }
  await ElMessageBox.confirm('确定移除该事项的 Word 模板吗？', '移除模板', { type: 'warning' })
  await deleteItemTemplate(selected.value.item.id)
  ElMessage.success('模板已移除')
  await loadTemplate(selected.value.item.id)
}

async function refreshSelected() {
  if (!selected.value) return
  const id = selected.value.item.id
  const response = await fetchItemDetail(id)
  selected.value = response.data.data
  Object.assign(basicForm, response.data.data.item)
  const check = await fetchCompleteness(id)
  completeness.value = check.data.data
  await loadTemplate(id)
}

function search() {
  filters.page = 1
  loadItems().then(() => {
    if (items.value.length) selectItem(items.value[0])
    else {
      selected.value = null
      completeness.value = null
    }
  })
}

function changePage(page: number) {
  filters.page = page
  loadItems()
}

async function saveBasic() {
  if (!selected.value) return
  await updateItem(selected.value.item.id, {
    summary: basicForm.summary,
    applicableDesc: basicForm.applicableDesc,
    timeLimit: basicForm.timeLimit,
    expectedDays: basicForm.expectedDays,
    onlineAvailable: basicForm.onlineAvailable,
    offlineChannel: basicForm.offlineChannel,
    matchKeywords: basicForm.matchKeywords,
    academicYear: basicForm.academicYear,
    status: basicForm.status
  })
  ElMessage.success('基本信息已保存')
  await loadItems()
  await refreshSelected()
}

async function toggleStatus() {
  if (!selected.value) return
  const target = basicForm.status === 1 ? 0 : 1
  await updateItem(selected.value.item.id, { status: target })
  basicForm.status = target
  ElMessage.success(target === 1 ? '事项已启用' : '事项已停用')
  await loadItems()
}

async function removeItem() {
  if (!selected.value) return
  await ElMessageBox.confirm(
    `确定删除事项「${selected.value.item.itemName}」吗？已有办件的事项无法删除，可改为停用。`,
    '删除事项',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
  )
  await deleteItem(selected.value.item.id)
  ElMessage.success('事项已删除')
  selected.value = null
  completeness.value = null
  await loadItems()
}

// —— 新建事项 ——
const itemDialog = reactive({
  visible: false,
  saving: false,
  form: {
    itemCode: '',
    itemName: '',
    categoryId: null as number | null,
    academicYear: '2025-2026',
    timeLimit: '',
    expectedDays: 10,
    onlineAvailable: 1,
    matchKeywords: '',
    summary: ''
  }
})

function openCreateItem() {
  itemDialog.form.itemCode = ''
  itemDialog.form.itemName = ''
  itemDialog.form.categoryId = categories.value[0]?.id ?? null
  itemDialog.form.academicYear = filters.academicYear
  itemDialog.form.timeLimit = ''
  itemDialog.form.expectedDays = 10
  itemDialog.form.onlineAvailable = 1
  itemDialog.form.matchKeywords = ''
  itemDialog.form.summary = ''
  itemDialog.visible = true
}

async function submitCreateItem() {
  if (!itemDialog.form.itemCode.trim() || !itemDialog.form.itemName.trim()) {
    ElMessage.warning('请填写事项编码与名称')
    return
  }
  if (!itemDialog.form.categoryId) {
    ElMessage.warning('请选择分类')
    return
  }
  itemDialog.saving = true
  try {
    const response = await createItem({
      itemCode: itemDialog.form.itemCode.trim(),
      itemName: itemDialog.form.itemName.trim(),
      categoryId: itemDialog.form.categoryId,
      academicYear: itemDialog.form.academicYear,
      timeLimit: itemDialog.form.timeLimit || undefined,
      expectedDays: itemDialog.form.expectedDays || undefined,
      onlineAvailable: itemDialog.form.onlineAvailable,
      matchKeywords: itemDialog.form.matchKeywords || undefined,
      summary: itemDialog.form.summary || undefined
    })
    ElMessage.success('事项已创建，请继续配置步骤与材料')
    itemDialog.visible = false
    await loadItems()
    const created = items.value.find((item) => item.id === response.data.data.id)
    if (created) await selectItem(created)
  } finally {
    itemDialog.saving = false
  }
}

// —— 子配置对话框 ——
type SubType = 'step' | 'material' | 'condition'
const subDialog = reactive({
  visible: false,
  type: 'step' as SubType,
  editingId: null as number | null,
  saving: false,
  step: {
    stepNo: 1,
    stepName: '',
    stepType: 2,
    handlerType: 4,
    handlerOrgId: null as number | null,
    handlerRoleId: null as number | null,
    handlerUserId: null as number | null,
    handleMode: 1,
    duration: '',
    description: ''
  },
  material: { materialName: '', copies: 1, obtainWay: '', needSeal: 0, required: 1, needUpload: 0, sortNo: 0 },
  condition: { conditionType: 'grade', operator: 'eq', valueJson: '{"values":["2023"]}', description: '' }
})

function defaultStep() {
  return {
    stepNo: (selected.value?.steps.length || 0) + 1,
    stepName: '',
    stepType: 2,
    handlerType: 4,
    handlerOrgId: null as number | null,
    handlerRoleId: null as number | null,
    handlerUserId: null as number | null,
    handleMode: 1,
    duration: '',
    description: ''
  }
}

function onStepTypeChange() {
  if (subDialog.step.stepType !== 2) {
    subDialog.step.handlerType = 5
    subDialog.step.handlerOrgId = null
    subDialog.step.handlerRoleId = null
    subDialog.step.handlerUserId = null
  } else if (subDialog.step.handlerType === 5) {
    subDialog.step.handlerType = 4
  }
}

function onHandlerTypeChange() {
  const step = subDialog.step
  if (step.handlerType === 1) {
    step.handlerRoleId = null
    step.handlerUserId = null
  } else if (step.handlerType === 2) {
    step.handlerUserId = null
    step.handlerOrgId = null
  } else if (step.handlerType === 3) {
    step.handlerOrgId = null
    step.handlerRoleId = null
  } else {
    step.handlerOrgId = null
    step.handlerRoleId = null
    step.handlerUserId = null
  }
}

function openSub(type: SubType, row?: Record<string, any>) {
  if (!selected.value) return
  subDialog.type = type
  subDialog.editingId = row?.id ?? null
  if (type === 'step') {
    subDialog.step = row
      ? {
          stepNo: row.stepNo,
          stepName: row.stepName,
          stepType: row.stepType ?? 2,
          handlerType: row.handlerType ?? (row.handlerOrgId ? 1 : 4),
          handlerOrgId: row.handlerOrgId ?? null,
          handlerRoleId: row.handlerRoleId ?? null,
          handlerUserId: row.handlerUserId ?? null,
          handleMode: row.handleMode,
          duration: row.duration || '',
          description: row.description || ''
        }
      : defaultStep()
  } else if (type === 'material') {
    subDialog.material = row
      ? { materialName: row.materialName, copies: row.copies, obtainWay: row.obtainWay || '', needSeal: row.needSeal, required: row.required, needUpload: row.needUpload ?? 0, sortNo: row.sortNo }
      : { materialName: '', copies: 1, obtainWay: '', needSeal: 0, required: 1, needUpload: 0, sortNo: 0 }
  } else {
    subDialog.condition = row
      ? { conditionType: row.conditionType, operator: row.operator, valueJson: row.valueJson, description: row.description || '' }
      : { conditionType: 'grade', operator: 'eq', valueJson: '{"values":["2023"]}', description: '' }
  }
  subDialog.visible = true
}

async function submitSub() {
  if (!selected.value) return
  const itemId = selected.value.item.id
  subDialog.saving = true
  try {
    if (subDialog.type === 'step') {
      if (!subDialog.step.stepName.trim()) {
        ElMessage.warning('请填写步骤名称')
        return
      }
      if (subDialog.step.stepType === 2) {
        if (subDialog.step.handlerType === 1 && !subDialog.step.handlerOrgId) {
          ElMessage.warning('请选择承办部门')
          return
        }
        if (subDialog.step.handlerType === 2 && !subDialog.step.handlerRoleId) {
          ElMessage.warning('请选择处理角色')
          return
        }
        if (subDialog.step.handlerType === 3 && !subDialog.step.handlerUserId) {
          ElMessage.warning('请选择处理成员')
          return
        }
      }
      const payload = {
        ...subDialog.step,
        stepName: subDialog.step.stepName.trim(),
        handlerOrgId: subDialog.step.handlerOrgId ?? null,
        handlerRoleId: subDialog.step.handlerRoleId ?? null,
        handlerUserId: subDialog.step.handlerUserId ?? null
      }
      if (subDialog.editingId) await updateStep(subDialog.editingId, payload)
      else await createStep(itemId, payload)
    } else if (subDialog.type === 'material') {
      if (!subDialog.material.materialName.trim()) {
        ElMessage.warning('请填写材料名称')
        return
      }
      const payload = { ...subDialog.material, materialName: subDialog.material.materialName.trim() }
      if (subDialog.editingId) await updateMaterial(subDialog.editingId, payload)
      else await createMaterial(itemId, payload)
    } else {
      let parsed: unknown
      try {
        parsed = JSON.parse(subDialog.condition.valueJson)
      } catch {
        ElMessage.warning('条件取值需为合法 JSON，如 {"values":["2023"]}')
        return
      }
      const payload = { ...subDialog.condition, valueJson: JSON.stringify(parsed) }
      if (subDialog.editingId) await updateCondition(subDialog.editingId, payload)
      else await createCondition(itemId, payload)
    }
    ElMessage.success('已保存')
    subDialog.visible = false
    await refreshSelected()
    await loadItems()
  } finally {
    subDialog.saving = false
  }
}

async function removeSub(type: SubType, row: BizItemStep | BizItemMaterial | BizCondition) {
  const names: Record<SubType, string> = { step: '步骤', material: '材料', condition: '条件' }
  await ElMessageBox.confirm(`确定删除该${names[type]}吗？`, `删除${names[type]}`,
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' })
  if (type === 'step') await deleteStep((row as BizItemStep).id)
  else if (type === 'material') await deleteMaterial((row as BizItemMaterial).id)
  else await deleteCondition((row as BizCondition).id)
  ElMessage.success('已删除')
  await refreshSelected()
  await loadItems()
}

function conditionText(condition: BizCondition) {
  const type = CONDITION_TYPES.find((item) => item.value === condition.conditionType)?.label ?? condition.conditionType
  const operator = OPERATORS.find((item) => item.value === condition.operator)?.label ?? condition.operator
  return `${type} ${operator} ${condition.valueJson}`
}

function openItem(row: BizItemRow) {
  selectItem(row)
}

const completenessTone = (percent: number) => (percent >= 90 ? 'ok' : percent >= 60 ? 'warn' : 'danger')

onMounted(async () => {
  await Promise.all([loadCategories(), loadHandlerOptions()])
  await loadItems()
  if (items.value.length) {
    await selectItem(items.value[0])
  }
})
</script>

<template>
  <section>
<div class="config-layout">
      <div class="card list-pane">
        <div class="list-filters">
          <el-input
            v-model="filters.keyword"
            placeholder="搜索名称/编码/关键词"
            clearable
            @keyup.enter="search"
            @clear="search"
          />
          <div class="filter-row">
            <el-select v-model="filters.categoryId" placeholder="全部分类" clearable @change="search">
              <el-option v-for="category in categories" :key="category.id" :label="category.categoryName" :value="category.id" />
            </el-select>
            <el-select v-model="filters.status" placeholder="全部状态" clearable @change="search">
              <el-option label="启用" :value="1" />
              <el-option label="停用" :value="0" />
            </el-select>
            <el-select v-model="filters.academicYear" @change="search">
              <el-option v-for="year in ACADEMIC_YEARS" :key="year" :label="year" :value="year" />
            </el-select>
          </div>
        </div>

        <div v-loading="loading" class="item-list">
          <button
            v-for="row in items"
            :key="row.id"
            type="button"
            class="item-card"
            :class="{ 'is-on': selected?.item.id === row.id }"
            @click="openItem(row)"
          >
            <div class="item-line">
              <strong>{{ row.itemName }}</strong>
              <span class="pill" :class="row.status === 1 ? 'pill--ok' : ''">{{ row.status === 1 ? '启用' : '停用' }}</span>
            </div>
            <span class="item-code">{{ row.itemCode }} · {{ row.academicYear || '—' }} · v{{ row.version || 1 }}</span>
          </button>
          <p v-if="!items.length && !loading" class="empty-text">暂无事项，点击下方新建</p>
        </div>

        <div class="list-foot">
          <el-pagination
            v-if="total > filters.size"
            small
            layout="prev, pager, next"
            :total="total"
            :page-size="filters.size"
            :current-page="filters.page"
            @current-change="changePage"
          />
          <el-button type="primary" plain @click="openCreateItem">新建事项</el-button>
        </div>
      </div>

      <div v-if="selected" v-loading="detailLoading" class="card detail-pane">
        <div class="detail-head">
          <div>
            <h2>{{ selected.item.itemName }}</h2>
            <p class="sub-line">
              {{ selected.item.itemCode }} · 学年 {{ selected.item.academicYear || '—' }} · 版本 v{{ selected.item.version || 1 }}
            </p>
          </div>
          <div class="head-actions">
            <el-switch
              :model-value="basicForm.status"
              :active-value="1"
              :inactive-value="0"
              active-text="启用"
              inactive-text="停用"
              @change="toggleStatus"
            />
            <el-button type="danger" link @click="removeItem">删除</el-button>
          </div>
        </div>

        <el-tabs v-model="activeTab">
          <el-tab-pane label="基本信息" name="basic">
            <el-form label-width="110px" class="basic-form">
              <el-form-item label="一句话说明">
                <el-input v-model="basicForm.summary" type="textarea" :rows="2" maxlength="500" />
              </el-form-item>
              <el-form-item label="适用对象">
                <el-input v-model="basicForm.applicableDesc" type="textarea" :rows="2" maxlength="500" />
              </el-form-item>
              <el-form-item label="办理时限">
                <el-input v-model="basicForm.timeLimit" placeholder="如 5 个工作日" />
              </el-form-item>
              <el-form-item label="预计办结天数">
                <el-input-number v-model="basicForm.expectedDays" :min="0" :max="365" />
              </el-form-item>
              <el-form-item label="匹配关键词">
                <el-input v-model="basicForm.matchKeywords" placeholder="逗号分隔，如：助学金,补助,困难认定" />
              </el-form-item>
              <el-form-item label="在线办理">
                <el-switch v-model="basicForm.onlineAvailable" :active-value="1" :inactive-value="0" />
              </el-form-item>
              <el-form-item label="线下渠道">
                <el-input v-model="basicForm.offlineChannel" placeholder="仅线下办理时说明渠道" />
              </el-form-item>
              <el-form-item label="适用学年">
                <el-select v-model="basicForm.academicYear" style="width: 180px">
                  <el-option v-for="year in ACADEMIC_YEARS" :key="year" :label="year" :value="year" />
                </el-select>
              </el-form-item>
              <el-form-item>
                <el-button type="primary" @click="saveBasic">保存基本信息</el-button>
              </el-form-item>
            </el-form>
          </el-tab-pane>

          <el-tab-pane :label="`步骤（${selected.steps.length}）`" name="steps">
            <div class="tab-toolbar">
              <el-button type="primary" plain size="small" @click="openSub('step')">新增步骤</el-button>
            </div>
            <el-table :data="selected.steps" size="small">
              <el-table-column prop="stepNo" label="序号" width="60" />
              <el-table-column prop="stepName" label="节点名称" min-width="130" />
              <el-table-column label="类型" width="84">
                <template #default="{ row }">
                  <el-tag size="small" :type="row.stepType === 1 ? 'info' : row.stepType === 3 ? 'warning' : 'primary'">
                    {{ stepTypeText(row) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="处理人" min-width="170" show-overflow-tooltip>
                <template #default="{ row }">{{ stepHandlerText(row) }}</template>
              </el-table-column>
              <el-table-column label="方式" width="72">
                <template #default="{ row }">{{ row.handleMode === 1 ? '线上' : '线下' }}</template>
              </el-table-column>
              <el-table-column prop="duration" label="时长" width="100" />
              <el-table-column prop="description" label="说明" min-width="160" show-overflow-tooltip />
              <el-table-column label="操作" width="120" fixed="right">
                <template #default="{ row }">
                  <el-button link type="primary" size="small" @click="openSub('step', row)">编辑</el-button>
                  <el-button link type="danger" size="small" @click="removeSub('step', row)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>

          <el-tab-pane :label="`材料（${selected.materials.length}）`" name="materials">
            <div class="tab-toolbar">
              <el-button type="primary" plain size="small" @click="openSub('material')">新增材料</el-button>
            </div>
            <el-table :data="selected.materials" size="small">
              <el-table-column prop="materialName" label="材料名称" min-width="150" />
              <el-table-column prop="copies" label="份数" width="70" />
              <el-table-column prop="obtainWay" label="获取方式" min-width="130" show-overflow-tooltip />
              <el-table-column label="盖章" width="70">
                <template #default="{ row }">{{ row.needSeal === 1 ? '需盖章' : '—' }}</template>
              </el-table-column>
              <el-table-column label="必需" width="70">
                <template #default="{ row }">{{ row.required === 1 ? '必需' : '选交' }}</template>
              </el-table-column>
              <el-table-column label="附件" width="80">
                <template #default="{ row }">{{ row.needUpload === 1 ? '需上传' : '—' }}</template>
              </el-table-column>
              <el-table-column label="操作" width="120" fixed="right">
                <template #default="{ row }">
                  <el-button link type="primary" size="small" @click="openSub('material', row)">编辑</el-button>
                  <el-button link type="danger" size="small" @click="removeSub('material', row)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>

          <el-tab-pane :label="`条件（${selected.conditions.length}）`" name="conditions">
            <div class="tab-toolbar">
              <el-button type="primary" plain size="small" @click="openSub('condition')">新增条件</el-button>
            </div>
            <el-table :data="selected.conditions" size="small">
              <el-table-column label="条件" min-width="240">
                <template #default="{ row }">{{ conditionText(row) }}</template>
              </el-table-column>
              <el-table-column prop="description" label="说明" min-width="140" show-overflow-tooltip />
              <el-table-column label="操作" width="120" fixed="right">
                <template #default="{ row }">
                  <el-button link type="primary" size="small" @click="openSub('condition', row)">编辑</el-button>
                  <el-button link type="danger" size="small" @click="removeSub('condition', row)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>

          <el-tab-pane label="Word 模板" name="template">
            <div class="tab-toolbar">
              <input
                ref="templateInput"
                type="file"
                accept=".docx"
                hidden
                @change="onTemplatePicked"
              />
              <el-button type="primary" plain size="small" :loading="templateUploading" @click="pickTemplate">
                上传学院申请表模板（.docx）
              </el-button>
              <el-button
                v-if="templateInfo?.configured"
                type="danger"
                link
                size="small"
                style="margin-left: 8px"
                @click="removeTemplate"
              >
                移除模板
              </el-button>
            </div>
            <p class="template-hint">
              模板需使用「标签 + 空白单元格」或「标签：____」格式；上传后自动提取填写字段，
              学生在表单页填写后可按原模板回填并下载打印。
            </p>
            <el-table v-if="templateInfo?.configured" :data="templateInfo.fields" size="small">
              <el-table-column prop="label" label="字段" min-width="140" />
              <el-table-column prop="type" label="类型" width="110" />
              <el-table-column prop="loc" label="模板位置" width="140" />
            </el-table>
            <p v-else class="empty-text">尚未上传模板</p>
          </el-tab-pane>

          <el-tab-pane label="完整度" name="completeness">
            <template v-if="completeness">
              <div class="completeness-head">
                <strong :class="'tone-' + completenessTone(completeness.percent)">{{ completeness.percent }}%</strong>
                <span>{{ completeness.okCount }} / {{ completeness.total }} 项已完善</span>
              </div>
              <div class="bar">
                <div class="bar-fill" :class="'bar-' + completenessTone(completeness.percent)" :style="{ width: completeness.percent + '%' }" />
              </div>
              <ul class="check-list">
                <li v-for="check in completeness.checks" :key="check.key" :class="{ 'is-missing': !check.ok }">
                  <span class="check-mark">{{ check.ok ? '✓' : '·' }}</span>
                  <div>
                    <strong>{{ check.label }}</strong>
                    <p>{{ check.ok ? '已完善' : check.hint }}</p>
                  </div>
                </li>
              </ul>
            </template>
          </el-tab-pane>
        </el-tabs>
      </div>

      <div v-else class="card detail-pane empty-pane">
        <p>从左侧选择一个事项开始配置</p>
      </div>
    </div>

    <el-dialog v-model="itemDialog.visible" title="新建事项" width="520px">
      <el-form label-width="100px">
        <el-form-item label="事项编码" required>
          <el-input v-model="itemDialog.form.itemCode" placeholder="如 SCHOLARSHIP_NATIONAL" />
        </el-form-item>
        <el-form-item label="事项名称" required>
          <el-input v-model="itemDialog.form.itemName" />
        </el-form-item>
        <el-form-item label="所属分类" required>
          <el-select v-model="itemDialog.form.categoryId" style="width: 100%">
            <el-option v-for="category in categories" :key="category.id" :label="category.categoryName" :value="category.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="适用学年">
          <el-select v-model="itemDialog.form.academicYear" style="width: 100%">
            <el-option v-for="year in ACADEMIC_YEARS" :key="year" :label="year" :value="year" />
          </el-select>
        </el-form-item>
        <el-form-item label="办理时限">
          <el-input v-model="itemDialog.form.timeLimit" placeholder="如 5 个工作日" />
        </el-form-item>
        <el-form-item label="预计天数">
          <el-input-number v-model="itemDialog.form.expectedDays" :min="0" :max="365" />
        </el-form-item>
        <el-form-item label="匹配关键词">
          <el-input v-model="itemDialog.form.matchKeywords" placeholder="逗号分隔" />
        </el-form-item>
        <el-form-item label="一句话说明">
          <el-input v-model="itemDialog.form.summary" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="itemDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="itemDialog.saving" @click="submitCreateItem">创建</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="subDialog.visible"
      :title="subDialog.type === 'step' ? (subDialog.editingId ? '编辑步骤' : '新增步骤') : subDialog.type === 'material' ? (subDialog.editingId ? '编辑材料' : '新增材料') : (subDialog.editingId ? '编辑条件' : '新增条件')"
      width="500px"
    >
      <el-form v-if="subDialog.type === 'step'" label-width="100px">
        <el-form-item label="序号" required>
          <el-input-number v-model="subDialog.step.stepNo" :min="1" :max="99" />
        </el-form-item>
        <el-form-item label="节点名称" required>
          <el-input v-model="subDialog.step.stepName" />
        </el-form-item>
        <el-form-item label="节点类型">
          <el-radio-group v-model="subDialog.step.stepType" @change="onStepTypeChange">
            <el-radio :value="1">发起节点</el-radio>
            <el-radio :value="2">审批节点</el-radio>
            <el-radio :value="3">系统自动</el-radio>
          </el-radio-group>
        </el-form-item>
        <template v-if="subDialog.step.stepType === 2">
          <el-form-item label="处理人类型" required>
            <el-select v-model="subDialog.step.handlerType" style="width: 100%" @change="onHandlerTypeChange">
              <el-option :value="1" label="指定部门（业务教师）" />
              <el-option :value="2" label="指定角色" />
              <el-option :value="3" label="指定成员" />
              <el-option :value="4" label="申请人辅导员" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="subDialog.step.handlerType === 1" label="承办部门" required>
            <el-select v-model="subDialog.step.handlerOrgId" placeholder="选择承办部门" style="width: 100%">
              <el-option v-for="org in orgs" :key="org.id" :value="org.id" :label="org.orgName" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="subDialog.step.handlerType === 2" label="处理角色" required>
            <el-select v-model="subDialog.step.handlerRoleId" placeholder="选择处理角色" style="width: 100%">
              <el-option v-for="role in roles" :key="role.id" :value="role.id" :label="`${role.roleName}（${role.roleCode}）`" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="subDialog.step.handlerType === 2" label="限定部门">
            <el-select v-model="subDialog.step.handlerOrgId" placeholder="不选则全局" clearable style="width: 100%">
              <el-option v-for="org in orgs" :key="org.id" :value="org.id" :label="org.orgName" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="subDialog.step.handlerType === 3" label="处理成员" required>
            <el-select v-model="subDialog.step.handlerUserId" placeholder="选择处理成员" filterable style="width: 100%">
              <el-option
                v-for="user in userOptions"
                :key="user.id"
                :value="user.id"
                :label="`${user.realName || '未命名'}（${user.workNo || user.studentNo || '#' + user.id}）`"
              />
            </el-select>
          </el-form-item>
          <el-form-item v-if="subDialog.step.handlerType === 4" label="处理人">
            <span style="color: var(--text-3); font-size: 13px">由学生档案中绑定的辅导员处理</span>
          </el-form-item>
        </template>
        <el-form-item v-else label="处理人">
          <span style="color: var(--text-3); font-size: 13px">
            {{ subDialog.step.stepType === 1 ? '发起节点由申请人提交，无需配置审批人' : '系统自动节点无需配置处理人，仅管理员可代为处理' }}
          </span>
        </el-form-item>
        <el-form-item label="办理方式">
          <el-radio-group v-model="subDialog.step.handleMode">
            <el-radio :value="1">线上</el-radio>
            <el-radio :value="2">线下</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="时长">
          <el-input v-model="subDialog.step.duration" placeholder="如 3个工作日" />
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="subDialog.step.description" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>

      <el-form v-else-if="subDialog.type === 'material'" label-width="90px">
        <el-form-item label="材料名称" required>
          <el-input v-model="subDialog.material.materialName" />
        </el-form-item>
        <el-form-item label="份数">
          <el-input-number v-model="subDialog.material.copies" :min="1" :max="20" />
        </el-form-item>
        <el-form-item label="获取方式">
          <el-input v-model="subDialog.material.obtainWay" placeholder="如 学工系统下载 / 学院开具" />
        </el-form-item>
        <el-form-item label="需盖章">
          <el-switch v-model="subDialog.material.needSeal" :active-value="1" :inactive-value="0" />
        </el-form-item>
        <el-form-item label="必需项">
          <el-switch v-model="subDialog.material.required" :active-value="1" :inactive-value="0" />
        </el-form-item>
        <el-form-item label="附件">
          <el-switch v-model="subDialog.material.needUpload" :active-value="1" :inactive-value="0" />
        </el-form-item>
        <el-form-item label="排序号">
          <el-input-number v-model="subDialog.material.sortNo" :min="0" :max="99" />
        </el-form-item>
      </el-form>

      <el-form v-else label-width="90px">
        <el-form-item label="条件类型" required>
          <el-select v-model="subDialog.condition.conditionType" style="width: 100%">
            <el-option v-for="type in CONDITION_TYPES" :key="type.value" :label="type.label" :value="type.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="比较方式">
          <el-select v-model="subDialog.condition.operator" style="width: 100%">
            <el-option v-for="operator in OPERATORS" :key="operator.value" :label="operator.label" :value="operator.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="取值 JSON" required>
          <el-input
            v-model="subDialog.condition.valueJson"
            type="textarea"
            :rows="2"
            placeholder='如 {"values":["2023"]} 或 {"value":2}'
          />
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="subDialog.condition.description" />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="subDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="subDialog.saving" @click="submitSub">保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.config-layout {
  display: grid;
  grid-template-columns: 350px 1fr;
  gap: 14px;
  align-items: start;
}

.list-pane {
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  position: sticky;
  top: 14px;
}

.list-filters {
  display: grid;
  gap: 8px;
}

.filter-row {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
}

.item-list {
  display: grid;
  gap: 8px;
  min-height: 120px;
}

.item-card {
  text-align: left;
  border: 1px solid var(--sep);
  border-radius: 12px;
  padding: 10px 14px;
  background: var(--surface);
  cursor: pointer;
  display: grid;
  gap: 4px;
  transition: all 0.15s ease;
}

.item-card:hover {
  border-color: var(--accent);
}

.item-card.is-on {
  border-color: var(--accent);
  background: var(--accent-soft);
}

.item-line {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}

.item-line strong {
  font-size: 13.5px;
}

.item-code {
  font-size: 11.5px;
  color: var(--text-3);
  font-family: var(--mono);
}

.list-foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.detail-pane {
  padding: 18px 22px;
  min-height: 460px;
}

.detail-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 8px;
}

.detail-head h2 {
  margin: 0 0 4px;
  font-size: 18px;
  font-weight: 680;
}

.sub-line {
  margin: 0;
  font-size: 12px;
  color: var(--text-3);
  font-family: var(--mono);
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.basic-form {
  max-width: 640px;
  padding-top: 6px;
}

.tab-toolbar {
  margin-bottom: 10px;
}

.completeness-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
  margin-bottom: 10px;
}

.completeness-head strong {
  font-size: 32px;
  font-weight: 700;
}

.tone-ok {
  color: var(--ok);
}

.tone-warn {
  color: var(--warn);
}

.tone-danger {
  color: #d70015;
}

.bar {
  height: 8px;
  border-radius: 980px;
  background: var(--surface-sunken);
  overflow: hidden;
  margin-bottom: 18px;
}

.bar-fill {
  height: 100%;
  border-radius: 980px;
  transition: width 0.3s ease;
}

.bar-ok {
  background: var(--ok);
}

.bar-warn {
  background: #ff9f0a;
}

.bar-danger {
  background: #d70015;
}

.check-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.check-list li {
  display: flex;
  gap: 10px;
  padding: 10px 14px;
  border-radius: 12px;
  background: var(--surface-sunken);
}

.check-list li.is-missing {
  background: rgba(255, 159, 10, 0.1);
}

.check-mark {
  font-weight: 700;
  color: var(--ok);
}

.is-missing .check-mark {
  color: var(--warn);
}

.check-list strong {
  font-size: 13px;
}

.check-list p {
  margin: 2px 0 0;
  font-size: 11.5px;
  color: var(--text-3);
}

.empty-pane {
  display: grid;
  place-items: center;
  color: var(--text-3);
}

.empty-text {
  color: var(--text-3);
  font-size: 13px;
  margin: 12px 0;
  text-align: center;
}

.template-hint {
  margin: 4px 0 12px;
  font-size: 12px;
  color: var(--text-3);
  line-height: 1.6;
}

@media (max-width: 980px) {
  .config-layout {
    grid-template-columns: 1fr;
  }

  .list-pane {
    position: static;
  }

  .check-list {
    grid-template-columns: 1fr;
  }
}
</style>
