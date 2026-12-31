<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, ElTree } from 'element-plus'
import {
  assignRoleMenus,
  assignUserRoles,
  createAdminMenu,
  createAdminOrg,
  createAdminRole,
  createAdminUser,
  deleteAdminMenu,
  deleteAdminOrg,
  deleteAdminRole,
  fetchAdminMenus,
  fetchAdminOrgs,
  fetchAdminRoles,
  fetchAdminUsers,
  fetchRoleMenuIds,
  fetchStaffs,
  updateAdminMenu,
  updateAdminOrg,
  updateAdminRole,
  updateAdminUser,
  type AdminMenuNode,
  type AdminOrg,
  type AdminRole,
  type AdminUserRow,
  type StaffOption
} from '@/api/admin'

const activeTab = ref('users')
const users = ref<AdminUserRow[]>([])
const total = ref(0)
const loading = ref(false)
const roles = ref<AdminRole[]>([])
const staffs = ref<StaffOption[]>([])
const orgs = ref<AdminOrg[]>([])
const menuTree = ref<AdminMenuNode[]>([])
const selectedRoleId = ref<number | null>(null)
const checkedMenuIds = ref<number[]>([])
const treeRef = ref<InstanceType<typeof ElTree>>()
const roleSaving = ref(false)

const filters = reactive({
  keyword: '',
  roleId: null as number | null,
  page: 1,
  size: 8
})

const createDialog = reactive({
  visible: false,
  saving: false,
  accountType: 'student' as 'student' | 'staff',
  form: {
    studentNo: '',
    workNo: '',
    realName: '',
    password: '',
    roleIds: [] as number[],
    major: '',
    grade: '',
    className: '',
    enrollmentYear: '',
    studentStatus: '',
    difficultyLevel: '',
    phone: '',
    counselorId: '',
    orgId: ''
  }
})

function openCreate() {
  createDialog.accountType = 'student'
  createDialog.form = {
    studentNo: '',
    workNo: '',
    realName: '',
    password: '',
    roleIds: roles.value.filter((role) => role.roleCode === 'STUDENT').map((role) => role.id),
    major: '',
    grade: '',
    className: '',
    enrollmentYear: '',
    studentStatus: '在读',
    difficultyLevel: '',
    phone: '',
    counselorId: '',
    orgId: ''
  }
  createDialog.visible = true
}

async function submitCreate() {
  const form = createDialog.form
  if (createDialog.accountType === 'student' && !form.studentNo.trim()) {
    ElMessage.warning('请填写学号')
    return
  }
  if (createDialog.accountType === 'staff' && !form.workNo.trim()) {
    ElMessage.warning('请填写工号')
    return
  }
  if (!form.realName.trim()) {
    ElMessage.warning('请填写姓名')
    return
  }
  if (!form.roleIds.length) {
    ElMessage.warning('请至少选择一个角色')
    return
  }
  createDialog.saving = true
  try {
    const payload: Record<string, unknown> = {
      realName: form.realName.trim(),
      roleIds: form.roleIds
    }
    if (createDialog.accountType === 'student') payload.studentNo = form.studentNo.trim()
    else payload.workNo = form.workNo.trim()
    if (form.password) payload.password = form.password
    for (const key of ['major', 'grade', 'className', 'enrollmentYear', 'studentStatus', 'difficultyLevel', 'phone', 'counselorId', 'orgId'] as const) {
      if (form[key]) payload[key] = form[key]
    }
    const response = await createAdminUser(payload as never)
    const created = response.data.data
    createDialog.visible = false
    await loadUsers()
    ElMessageBox.alert(
      `账号 ${created.account} 已创建（${created.realName}），初始密码：${created.initialPassword}。请提醒用户首次登录后修改密码。`,
      '账号创建成功',
      { confirmButtonText: '知道了' }
    )
  } finally {
    createDialog.saving = false
  }
}

const editDialog = reactive({
  visible: false,
  saving: false,
  user: null as AdminUserRow | null,
  roleScopes: {} as Record<number, string>,
  form: {
    realName: '',
    phone: '',
    email: '',
    major: '',
    grade: '',
    className: '',
    enrollmentYear: '',
    studentStatus: '',
    difficultyLevel: '',
    status: '1',
    counselorId: '',
    orgId: ''
  }
})

async function loadUsers() {
  loading.value = true
  try {
    const response = await fetchAdminUsers({
      keyword: filters.keyword || undefined,
      roleId: filters.roleId ?? undefined,
      page: filters.page,
      size: filters.size
    })
    users.value = response.data.data.records
    total.value = response.data.data.total
  } finally {
    loading.value = false
  }
}

function search() {
  filters.page = 1
  loadUsers()
}

function changePage(page: number) {
  filters.page = page
  loadUsers()
}

function openEdit(row: AdminUserRow) {
  editDialog.user = row
  const scopes: Record<number, string> = {}
  row.roles.forEach((role) => {
    scopes[role.id] = role.orgId == null ? '' : String(role.orgId)
  })
  editDialog.roleScopes = scopes
  editDialog.form = {
    realName: row.realName || '',
    phone: row.phone || '',
    email: row.email || '',
    major: row.major || '',
    grade: row.grade || '',
    className: row.className || '',
    enrollmentYear: row.enrollmentYear == null ? '' : String(row.enrollmentYear),
    studentStatus: row.studentStatus || '',
    difficultyLevel: row.difficultyLevel == null ? '0' : String(row.difficultyLevel),
    status: String(row.status ?? 1),
    counselorId: row.counselorId == null ? '' : String(row.counselorId),
    orgId: row.orgId == null ? '' : String(row.orgId)
  }
  editDialog.visible = true
}

function toggleRoleScope(roleId: number, checked: boolean) {
  const next = { ...editDialog.roleScopes }
  if (checked) next[roleId] = ''
  else delete next[roleId]
  editDialog.roleScopes = next
}

async function submitEdit() {
  if (!editDialog.user) return
  if (!Object.keys(editDialog.roleScopes).length) {
    ElMessage.warning('请至少保留一个角色')
    return
  }
  editDialog.saving = true
  try {
    const payload: Record<string, string> = {}
    Object.entries(editDialog.form).forEach(([key, value]) => {
      if (value !== '') payload[key] = value
    })
    // 可清空字段显式传空串：困难等级归零为未认定，解绑辅导员/部门
    const clearableForm = editDialog.form as Record<string, string>
    for (const key of ['difficultyLevel', 'counselorId', 'orgId']) {
      if (clearableForm[key] === '') payload[key] = ''
    }
    const assignments = Object.entries(editDialog.roleScopes).map(([roleId, orgId]) => ({
      roleId: Number(roleId),
      orgId: orgId ? Number(orgId) : null
    }))
    await updateAdminUser(editDialog.user.id, payload)
    await assignUserRoles(editDialog.user.id, assignments)
    ElMessage.success('已保存，角色与学籍信息即时生效')
    editDialog.visible = false
    await loadUsers()
  } finally {
    editDialog.saving = false
  }
}

async function loadRolesAndMenus() {
  const [roleResponse, menuResponse] = await Promise.all([fetchAdminRoles(), fetchAdminMenus()])
  roles.value = roleResponse.data.data
  menuTree.value = menuResponse.data.data
  if (selectedRoleId.value && !roles.value.some((role) => role.id === selectedRoleId.value)) {
    selectedRoleId.value = null
  }
  if (!selectedRoleId.value && roles.value.length) {
    await selectRole(roles.value[0].id)
  } else if (selectedRoleId.value) {
    await selectRole(selectedRoleId.value)
  }
}

// —— D1 角色 CRUD ——
const roleDialog = reactive({
  visible: false,
  saving: false,
  editingId: null as number | null,
  form: { roleCode: '', roleName: '', remark: '', status: 1 }
})

function openRoleDialog(row?: AdminRole) {
  if (row) {
    roleDialog.editingId = row.id
    roleDialog.form = {
      roleCode: row.roleCode,
      roleName: row.roleName,
      remark: row.remark || '',
      status: row.status
    }
  } else {
    roleDialog.editingId = null
    roleDialog.form = { roleCode: '', roleName: '', remark: '', status: 1 }
  }
  roleDialog.visible = true
}

async function submitRole() {
  if (!roleDialog.form.roleCode.trim() || !roleDialog.form.roleName.trim()) {
    ElMessage.warning('请填写角色编码与角色名称')
    return
  }
  roleDialog.saving = true
  try {
    const payload = {
      roleCode: roleDialog.form.roleCode.trim().toUpperCase(),
      roleName: roleDialog.form.roleName.trim(),
      remark: roleDialog.form.remark.trim(),
      status: roleDialog.form.status
    }
    if (roleDialog.editingId) await updateAdminRole(roleDialog.editingId, payload)
    else await createAdminRole(payload)
    ElMessage.success('角色已保存')
    roleDialog.visible = false
    await loadRolesAndMenus()
  } finally {
    roleDialog.saving = false
  }
}

async function removeRole(row: AdminRole) {
  await ElMessageBox.confirm(`确定删除角色「${row.roleName}」吗？`, '删除角色',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' })
  await deleteAdminRole(row.id)
  ElMessage.success('角色已删除')
  await loadRolesAndMenus()
}

// —— D1 菜单 CRUD ——
interface FlatMenu extends AdminMenuNode {
  level: number
}
const flatMenus = computed<FlatMenu[]>(() => {
  const out: FlatMenu[] = []
  const walk = (nodes: AdminMenuNode[], level: number) => {
    nodes.forEach((node) => {
      out.push({ ...node, level })
      if (node.children?.length) walk(node.children, level + 1)
    })
  }
  walk(menuTree.value, 0)
  return out
})

const menuDialog = reactive({
  visible: false,
  saving: false,
  editingId: null as number | null,
  form: {
    parentId: 0,
    menuName: '',
    menuType: 'C',
    routePath: '',
    component: '',
    icon: '',
    permCode: '',
    sortNo: 0,
    visible: 1,
    status: 1
  }
})

function openMenuDialog(row?: AdminMenuNode, parentId?: number) {
  if (row) {
    menuDialog.editingId = row.id
    menuDialog.form = {
      parentId: row.parentId ?? 0,
      menuName: row.menuName,
      menuType: row.menuType || 'C',
      routePath: row.routePath || row.path || '',
      component: row.component || '',
      icon: row.icon || '',
      permCode: row.permCode || row.perms || '',
      sortNo: row.sortNo ?? 0,
      visible: row.visible ?? 1,
      status: row.status ?? 1
    }
  } else {
    menuDialog.editingId = null
    menuDialog.form = {
      parentId: parentId ?? 0,
      menuName: '',
      menuType: 'C',
      routePath: '',
      component: '',
      icon: '',
      permCode: '',
      sortNo: 0,
      visible: 1,
      status: 1
    }
  }
  menuDialog.visible = true
}

async function submitMenu() {
  if (!menuDialog.form.menuName.trim() || !menuDialog.form.routePath.trim()) {
    ElMessage.warning('请填写菜单名称与路由路径')
    return
  }
  menuDialog.saving = true
  try {
    const payload = {
      parentId: menuDialog.form.parentId || 0,
      menuName: menuDialog.form.menuName.trim(),
      menuType: menuDialog.form.menuType,
      routePath: menuDialog.form.routePath.trim(),
      component: menuDialog.form.component.trim() || undefined,
      icon: menuDialog.form.icon.trim() || undefined,
      permCode: menuDialog.form.permCode.trim() || undefined,
      sortNo: menuDialog.form.sortNo,
      visible: menuDialog.form.visible,
      status: menuDialog.form.status
    }
    if (menuDialog.editingId) await updateAdminMenu(menuDialog.editingId, payload)
    else await createAdminMenu(payload)
    ElMessage.success('菜单已保存')
    menuDialog.visible = false
    await loadRolesAndMenus()
  } finally {
    menuDialog.saving = false
  }
}

async function removeMenu(row: AdminMenuNode) {
  await ElMessageBox.confirm(`确定删除菜单「${row.menuName}」吗？`, '删除菜单',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' })
  await deleteAdminMenu(row.id)
  ElMessage.success('菜单已删除')
  await loadRolesAndMenus()
}

async function selectRole(roleId: number) {
  selectedRoleId.value = roleId
  const response = await fetchRoleMenuIds(roleId)
  checkedMenuIds.value = response.data.data
  await nextTick()
  treeRef.value?.setCheckedKeys(checkedMenuIds.value, false)
}

async function saveRoleMenus() {
  if (!selectedRoleId.value || !treeRef.value) return
  roleSaving.value = true
  try {
    const checked = treeRef.value.getCheckedKeys(false) as number[]
    const half = treeRef.value.getHalfCheckedKeys() as number[]
    await assignRoleMenus(selectedRoleId.value, [...checked, ...half])
    ElMessage.success('菜单已保存，相关用户下次拉取菜单即生效')
  } finally {
    roleSaving.value = false
  }
}

const orgTree = computed(() => {
  const nodes = orgs.value.map((org) => ({ ...org, children: [] as AdminOrg[] }))
  const map = new Map(nodes.map((node) => [node.id, node]))
  const roots: AdminOrg[] = []
  for (const node of nodes) {
    const parent = node.parentId ? map.get(node.parentId) : undefined
    if (parent) parent.children.push(node)
    else roots.push(node)
  }
  return roots
})

const orgDialog = reactive({
  visible: false,
  saving: false,
  editingId: null as number | null,
  form: {
    orgName: '',
    orgType: 1,
    parentId: 0,
    sortNo: 0,
    status: 1
  }
})

function openOrgDialog(row?: AdminOrg, parentId?: number) {
  if (row) {
    orgDialog.editingId = row.id
    orgDialog.form = {
      orgName: row.orgName,
      orgType: row.orgType,
      parentId: row.parentId ?? 0,
      sortNo: row.sortNo ?? 0,
      status: row.status
    }
  } else {
    orgDialog.editingId = null
    orgDialog.form = {
      orgName: '',
      orgType: 1,
      parentId: parentId ?? 0,
      sortNo: 0,
      status: 1
    }
  }
  orgDialog.visible = true
}

async function submitOrg() {
  if (!orgDialog.form.orgName.trim()) {
    ElMessage.warning('请填写组织名称')
    return
  }
  orgDialog.saving = true
  try {
    const payload = {
      orgName: orgDialog.form.orgName.trim(),
      orgType: orgDialog.form.orgType,
      parentId: orgDialog.form.parentId || 0,
      sortNo: orgDialog.form.sortNo,
      status: orgDialog.form.status
    }
    if (orgDialog.editingId) await updateAdminOrg(orgDialog.editingId, payload)
    else await createAdminOrg(payload)
    ElMessage.success('组织已保存')
    orgDialog.visible = false
    await loadOrgs()
  } finally {
    orgDialog.saving = false
  }
}

async function removeOrg(row: AdminOrg) {
  await ElMessageBox.confirm(`确定删除组织「${row.orgName}」吗？`, '删除组织',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' })
  await deleteAdminOrg(row.id)
  ElMessage.success('组织已删除')
  await loadOrgs()
}

async function loadOrgs() {
  const response = await fetchAdminOrgs()
  orgs.value = response.data.data || []
}

function roleTone(roleCode: string) {
  if (roleCode === 'ADMIN') return 'pill--accent'
  if (roleCode === 'STAFF') return 'pill--ok'
  return ''
}

onMounted(async () => {
  await loadUsers()
  await loadRolesAndMenus()
  await loadOrgs()
  try {
    const response = await fetchStaffs()
    staffs.value = response.data.data
  } catch {
    staffs.value = []
  }
})
</script>

<template>
  <section>
<el-tabs v-model="activeTab">
      <el-tab-pane label="用户管理" name="users">
        <div class="filter-bar">
          <div class="filter-left">
            <el-input
              v-model="filters.keyword"
              placeholder="学号/工号/姓名"
              clearable
              style="width: 200px"
              @keyup.enter="search"
              @clear="search"
            />
            <el-select v-model="filters.roleId" placeholder="全部角色" clearable style="width: 140px" @change="search">
              <el-option v-for="role in roles" :key="role.id" :label="role.roleName" :value="role.id" />
            </el-select>
            <el-button @click="search">搜索</el-button>
          </div>
          <el-button type="primary" @click="openCreate">新建账号</el-button>
        </div>

        <el-table v-loading="loading" :data="users" class="table-card">
          <el-table-column label="账号" width="130">
            <template #default="{ row }">{{ row.studentNo || row.workNo }}</template>
          </el-table-column>
          <el-table-column prop="realName" label="姓名" width="100" />
          <el-table-column label="角色" width="220">
            <template #default="{ row }">
              <span v-for="role in row.roles" :key="role.id" class="pill role-pill" :class="roleTone(role.roleCode)">
                {{ role.roleName }}<template v-if="role.orgName"> · {{ role.orgName }}</template>
              </span>
            </template>
          </el-table-column>
          <el-table-column label="所属部门" width="150">
            <template #default="{ row }">
              <span class="muted">{{ row.orgName || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="学籍信息" min-width="200">
            <template #default="{ row }">
              <span class="muted">
                {{ [row.grade, row.major, row.className].filter(Boolean).join(' · ') || '—' }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="困难等级" width="90">
            <template #default="{ row }">
              {{ row.difficultyLevel == null || row.difficultyLevel === 0 ? '未认定' : row.difficultyLevel + ' 级' }}
            </template>
          </el-table-column>
          <el-table-column label="状态" width="80">
            <template #default="{ row }">
              <span class="pill" :class="row.status === 1 ? 'pill--ok' : ''">{{ row.status === 1 ? '正常' : '停用' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="最近登录" width="150">
            <template #default="{ row }">{{ row.lastLoginAt ? row.lastLoginAt.replace('T', ' ').slice(0, 16) : '—' }}</template>
          </el-table-column>
          <el-table-column label="操作" width="90" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div v-if="total > filters.size" class="pager">
          <el-pagination
            layout="prev, pager, next"
            :total="total"
            :page-size="filters.size"
            :current-page="filters.page"
            @current-change="changePage"
          />
        </div>
      </el-tab-pane>

      <el-tab-pane label="角色菜单" name="roles">
        <div class="role-layout">
          <div class="role-list">
            <el-button type="primary" plain size="small" @click="openRoleDialog()">新增角色</el-button>
            <div
              v-for="role in roles"
              :key="role.id"
              role="button"
              tabindex="0"
              class="role-card"
              :class="{ 'is-on': selectedRoleId === role.id }"
              @click="selectRole(role.id)"
              @keydown.enter="selectRole(role.id)"
            >
              <div class="role-card-top">
                <strong>
                  {{ role.roleName }}
                  <span v-if="role.builtin" class="pill">内置</span>
                  <span v-if="role.status === 0" class="pill">停用</span>
                </strong>
                <span class="role-actions">
                  <el-button link type="primary" size="small" @click.stop="openRoleDialog(role)">编辑</el-button>
                  <el-button
                    v-if="!role.builtin"
                    link
                    type="danger"
                    size="small"
                    @click.stop="removeRole(role)"
                  >删除</el-button>
                </span>
              </div>
              <span class="muted">{{ role.roleCode }}<template v-if="role.remark"> · {{ role.remark }}</template></span>
            </div>
          </div>
          <div class="menu-panel">
            <div class="menu-head">
              <span class="muted">勾选该角色可见的菜单与操作权限；保存后相关用户下次拉取菜单即生效。</span>
              <div class="menu-actions">
                <el-button plain size="small" @click="openMenuDialog()">新增菜单</el-button>
                <el-button type="primary" size="small" :loading="roleSaving" @click="saveRoleMenus">保存分配</el-button>
              </div>
            </div>
            <el-tree
              ref="treeRef"
              :data="menuTree"
              node-key="id"
              show-checkbox
              default-expand-all
              :props="{ label: 'menuName', children: 'children' }"
              class="menu-tree"
            >
              <template #default="{ data }">
                <span class="tree-node">
                  <span>
                    {{ data.menuName }}
                    <span v-if="data.perms" class="muted perm">{{ data.perms }}</span>
                    <span v-if="data.visible === 0" class="pill">隐藏</span>
                    <span v-if="data.status === 0" class="pill">停用</span>
                  </span>
                  <span class="tree-actions">
                    <el-button link type="primary" size="small" @click.stop="openMenuDialog(data)">编辑</el-button>
                    <el-button link type="primary" size="small" @click.stop="openMenuDialog(undefined, data.id)">新增下级</el-button>
                    <el-button
                      link
                      type="danger"
                      size="small"
                      :disabled="data.protected"
                      @click.stop="removeMenu(data)"
                    >删除</el-button>
                  </span>
                </span>
              </template>
            </el-tree>
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="组织管理" name="orgs">
        <div class="filter-bar">
          <span class="muted">维护学院与职能部门（树形层级）；有下级组织、用户、流程节点或角色范围引用时不可删除。</span>
          <el-button type="primary" @click="openOrgDialog()">新增组织</el-button>
        </div>
        <el-table
          :data="orgTree"
          row-key="id"
          default-expand-all
          :tree-props="{ children: 'children' }"
          class="table-card"
        >
          <el-table-column prop="orgName" label="组织名称" min-width="200" />
          <el-table-column label="类型" width="100">
            <template #default="{ row }">{{ row.orgType === 1 ? '学院' : '职能部门' }}</template>
          </el-table-column>
          <el-table-column prop="sortNo" label="排序" width="80" />
          <el-table-column label="状态" width="80">
            <template #default="{ row }">
              <span class="pill" :class="row.status === 1 ? 'pill--ok' : ''">{{ row.status === 1 ? '启用' : '停用' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="200" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openOrgDialog(undefined, row.id)">新增下级</el-button>
              <el-button link type="primary" size="small" @click="openOrgDialog(row)">编辑</el-button>
              <el-button link type="danger" size="small" @click="removeOrg(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="createDialog.visible" title="新建账号" width="560px">
      <el-form label-width="90px">
        <el-form-item label="账号类型">
          <el-radio-group v-model="createDialog.accountType">
            <el-radio value="student">学生（学号）</el-radio>
            <el-radio value="staff">教职工（工号）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="createDialog.accountType === 'student'" label="学号" required>
          <el-input v-model="createDialog.form.studentNo" placeholder="如 2025520538" />
        </el-form-item>
        <el-form-item v-else label="工号" required>
          <el-input v-model="createDialog.form.workNo" placeholder="如 STF001" />
        </el-form-item>
        <el-form-item label="姓名" required>
          <el-input v-model="createDialog.form.realName" />
        </el-form-item>
        <el-form-item label="初始密码">
          <el-input v-model="createDialog.form.password" placeholder="留空则默认 Campus@2026" show-password />
        </el-form-item>
        <el-form-item label="角色" required>
          <el-checkbox-group v-model="createDialog.form.roleIds">
            <el-checkbox v-for="role in roles" :key="role.id" :value="role.id">{{ role.roleName }}</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item v-if="createDialog.accountType === 'student'" label="专业">
          <el-input v-model="createDialog.form.major" />
        </el-form-item>
        <el-form-item v-if="createDialog.accountType === 'student'" label="年级">
          <el-input v-model="createDialog.form.grade" placeholder="如 2023" />
        </el-form-item>
        <el-form-item v-if="createDialog.accountType === 'student'" label="班级">
          <el-input v-model="createDialog.form.className" />
        </el-form-item>
        <el-form-item v-if="createDialog.accountType === 'student'" label="入学年份">
          <el-input v-model="createDialog.form.enrollmentYear" placeholder="如 2023" />
        </el-form-item>
        <el-form-item v-if="createDialog.accountType === 'student'" label="辅导员">
          <el-select v-model="createDialog.form.counselorId" clearable style="width: 100%" placeholder="选择辅导员">
            <el-option
              v-for="staff in staffs"
              :key="staff.id"
              :label="(staff.realName || '') + (staff.workNo ? '（' + staff.workNo + '）' : '')"
              :value="String(staff.id)"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="所属部门">
          <el-select v-model="createDialog.form.orgId" clearable style="width: 100%" placeholder="选择学院 / 职能部门">
            <el-option v-for="org in orgs" :key="org.id" :label="org.orgName" :value="String(org.id)" />
          </el-select>
        </el-form-item>
        <el-form-item label="手机号">
          <el-input v-model="createDialog.form.phone" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="createDialog.saving" @click="submitCreate">创建账号</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="editDialog.visible" title="编辑用户" width="560px">
      <template v-if="editDialog.user">
        <p class="edit-account">
          {{ editDialog.user.studentNo || editDialog.user.workNo }} · {{ editDialog.user.realName }}
        </p>
        <el-form label-width="90px">
          <el-form-item label="姓名">
            <el-input v-model="editDialog.form.realName" />
          </el-form-item>
          <el-form-item label="角色">
            <div class="role-scope-list">
              <div v-for="role in roles" :key="role.id" class="role-scope-row">
                <el-checkbox
                  :model-value="editDialog.roleScopes[role.id] !== undefined"
                  @change="(checked: boolean) => toggleRoleScope(role.id, checked)"
                >
                  {{ role.roleName }}
                </el-checkbox>
                <el-select
                  v-if="editDialog.roleScopes[role.id] !== undefined"
                  v-model="editDialog.roleScopes[role.id]"
                  clearable
                  size="small"
                  placeholder="全局（不限组织）"
                  style="width: 200px"
                >
                  <el-option v-for="org in orgs" :key="org.id" :label="org.orgName" :value="String(org.id)" />
                </el-select>
              </div>
              <p class="role-scope-hint">同一账号可同时拥有多个角色，每个角色可限定组织范围（如 A 部门管理员 + B 部门辅导员）。</p>
            </div>
          </el-form-item>
          <el-form-item label="手机号">
            <el-input v-model="editDialog.form.phone" />
          </el-form-item>
          <el-form-item label="邮箱">
            <el-input v-model="editDialog.form.email" />
          </el-form-item>
          <el-form-item label="专业">
            <el-input v-model="editDialog.form.major" />
          </el-form-item>
          <el-form-item label="年级">
            <el-input v-model="editDialog.form.grade" placeholder="如 2023" />
          </el-form-item>
          <el-form-item label="班级">
            <el-input v-model="editDialog.form.className" />
          </el-form-item>
          <el-form-item label="入学年份">
            <el-input v-model="editDialog.form.enrollmentYear" placeholder="如 2023" />
          </el-form-item>
          <el-form-item label="学籍状态">
            <el-select v-model="editDialog.form.studentStatus" clearable style="width: 100%">
              <el-option label="在读" value="在读" />
              <el-option label="休学" value="休学" />
              <el-option label="复学" value="复学" />
              <el-option label="保留学籍" value="保留学籍" />
              <el-option label="退学" value="退学" />
              <el-option label="毕业" value="毕业" />
            </el-select>
          </el-form-item>
          <el-form-item label="困难等级">
            <el-select v-model="editDialog.form.difficultyLevel" style="width: 100%">
              <el-option label="未认定" value="0" />
              <el-option label="1 级（一般困难）" value="1" />
              <el-option label="2 级（困难）" value="2" />
              <el-option label="3 级（特别困难）" value="3" />
            </el-select>
          </el-form-item>
          <el-form-item label="所属部门">
            <el-select v-model="editDialog.form.orgId" clearable style="width: 100%" placeholder="选择学院 / 职能部门">
              <el-option v-for="org in orgs" :key="org.id" :label="org.orgName" :value="String(org.id)" />
            </el-select>
          </el-form-item>
          <el-form-item label="辅导员">
            <el-select v-model="editDialog.form.counselorId" clearable style="width: 100%" placeholder="选择该学生的辅导员">
              <el-option
                v-for="staff in staffs"
                :key="staff.id"
                :label="(staff.realName || '') + (staff.workNo ? '（' + staff.workNo + '）' : '')"
                :value="String(staff.id)"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="账号状态">
            <el-radio-group v-model="editDialog.form.status">
              <el-radio value="1">正常</el-radio>
              <el-radio value="0">停用</el-radio>
            </el-radio-group>
          </el-form-item>
        </el-form>
      </template>
      <template #footer>
        <el-button @click="editDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="editDialog.saving" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="orgDialog.visible" :title="orgDialog.editingId ? '编辑组织' : '新增组织'" width="460px">
      <el-form label-width="90px">
        <el-form-item label="组织名称" required>
          <el-input v-model="orgDialog.form.orgName" placeholder="如 计算机科学与工程学院" />
        </el-form-item>
        <el-form-item label="组织类型">
          <el-radio-group v-model="orgDialog.form.orgType">
            <el-radio :value="1">学院</el-radio>
            <el-radio :value="2">职能部门</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="上级组织">
          <el-select v-model="orgDialog.form.parentId" style="width: 100%">
            <el-option :value="0" label="顶级组织" />
            <el-option
              v-for="org in orgs.filter((item) => item.id !== orgDialog.editingId)"
              :key="org.id"
              :value="org.id"
              :label="`${org.parentId ? '　└ ' : ''}${org.orgName}`"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="排序号">
          <el-input-number v-model="orgDialog.form.sortNo" :min="0" :max="999" />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="orgDialog.form.status">
            <el-radio :value="1">启用</el-radio>
            <el-radio :value="0">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="orgDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="orgDialog.saving" @click="submitOrg">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="roleDialog.visible" :title="roleDialog.editingId ? '编辑角色' : '新增角色'" width="460px">
      <el-form label-width="90px">
        <el-form-item label="角色编码" required>
          <el-input v-model="roleDialog.form.roleCode" placeholder="如 COLLEGE_REVIEW" :disabled="!!roleDialog.editingId" />
        </el-form-item>
        <el-form-item label="角色名称" required>
          <el-input v-model="roleDialog.form.roleName" placeholder="如 学院初审教师" />
        </el-form-item>
        <el-form-item label="角色说明">
          <el-input v-model="roleDialog.form.remark" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="roleDialog.form.status">
            <el-radio :value="1">启用</el-radio>
            <el-radio :value="0">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="roleDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="roleDialog.saving" @click="submitRole">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="menuDialog.visible" :title="menuDialog.editingId ? '编辑菜单' : '新增菜单'" width="520px">
      <el-form label-width="90px">
        <el-form-item label="上级菜单">
          <el-select v-model="menuDialog.form.parentId" style="width: 100%">
            <el-option :value="0" label="顶级菜单" />
            <el-option
              v-for="menu in flatMenus.filter((item) => item.id !== menuDialog.editingId)"
              :key="menu.id"
              :value="menu.id"
              :label="`${'　'.repeat(menu.level)}${menu.menuName}`"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="菜单名称" required>
          <el-input v-model="menuDialog.form.menuName" />
        </el-form-item>
        <el-form-item label="菜单类型">
          <el-radio-group v-model="menuDialog.form.menuType">
            <el-radio value="M">目录</el-radio>
            <el-radio value="C">菜单</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="路由路径" required>
          <el-input v-model="menuDialog.form.routePath" placeholder="如 /counselor/students" />
        </el-form-item>
        <el-form-item label="权限标识">
          <el-input v-model="menuDialog.form.permCode" placeholder="如 counselor:student" />
        </el-form-item>
        <el-form-item label="图标">
          <el-input v-model="menuDialog.form.icon" placeholder="如 users" />
        </el-form-item>
        <el-form-item label="排序号">
          <el-input-number v-model="menuDialog.form.sortNo" :min="0" :max="999" />
        </el-form-item>
        <el-form-item label="可见">
          <el-radio-group v-model="menuDialog.form.visible">
            <el-radio :value="1">可见</el-radio>
            <el-radio :value="0">隐藏（仅权限标识）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="menuDialog.form.status">
            <el-radio :value="1">启用</el-radio>
            <el-radio :value="0">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="menuDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="menuDialog.saving" @click="submitMenu">保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.filter-bar {
  display: flex;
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

.role-pill {
  margin-right: 6px;
}

.muted {
  color: var(--text-3);
  font-size: 12px;
}

.pager {
  display: flex;
  justify-content: center;
  margin-top: 16px;
}

.role-layout {
  display: grid;
  grid-template-columns: 240px 1fr;
  gap: 14px;
  align-items: start;
}

.role-list {
  display: grid;
  gap: 8px;
}

.role-card {
  text-align: left;
  border: 1px solid var(--sep);
  border-radius: 12px;
  padding: 12px 16px;
  background: var(--surface);
  cursor: pointer;
  display: grid;
  gap: 3px;
  transition: all 0.15s ease;
}

.role-card:hover {
  border-color: var(--accent);
}

.role-card.is-on {
  border-color: var(--accent);
  background: var(--accent-soft);
}

.role-card strong {
  font-size: 14px;
}

.role-card-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.role-actions {
  display: inline-flex;
  align-items: center;
}

.menu-actions {
  display: inline-flex;
  gap: 8px;
}

.tree-actions {
  display: inline-flex;
  align-items: center;
  margin-left: 8px;
}

.role-scope-list {
  display: grid;
  gap: 6px;
  width: 100%;
}

.role-scope-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.role-scope-hint {
  margin: 0;
  font-size: 12px;
  color: var(--text-3);
}

.menu-panel {
  background: var(--surface);
  border: 1px solid var(--sep);
  border-radius: var(--r-card);
  padding: 16px 20px;
}

.menu-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}

.menu-tree {
  --el-tree-node-hover-bg-color: var(--surface-sunken);
}

.tree-node {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}

.perm {
  font-family: var(--mono);
  font-size: 11px;
}

.edit-account {
  margin: 0 0 12px;
  color: var(--text-2);
  font-size: 13px;
}

@media (max-width: 900px) {
  .role-layout {
    grid-template-columns: 1fr;
  }
}
</style>
