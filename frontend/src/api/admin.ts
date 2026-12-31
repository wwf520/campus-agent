import http from './http'
import type { ApiResult } from '@/types/api'

export interface AdminUserRow {
  id: number
  studentNo?: string | null
  workNo?: string | null
  realName?: string | null
  gender?: number | null
  phone?: string | null
  email?: string | null
  major?: string | null
  grade?: string | null
  className?: string | null
  enrollmentYear?: number | null
  studentStatus?: string | null
  difficultyLevel?: number | null
  orgId?: number | null
  orgName?: string | null
  status: number
  lastLoginAt?: string | null
  counselorId?: number | null
  counselorName?: string | null
  roles: Array<{ id: number; roleCode: string; roleName: string; orgId?: number | null; orgName?: string | null }>
}

export interface AdminUserPage {
  records: AdminUserRow[]
  total: number
  size: number
  current: number
}

export interface AdminRole {
  id: number
  roleCode: string
  roleName: string
  remark?: string | null
  status: number
  builtin?: boolean
}

export interface AdminMenuNode {
  id: number
  parentId?: number | null
  menuName: string
  menuType: string
  path?: string | null
  routePath?: string | null
  component?: string | null
  icon?: string | null
  perms?: string | null
  permCode?: string | null
  sortNo: number
  visible?: number
  status?: number
  protected?: boolean
  children: AdminMenuNode[]
}

export interface RolePayload {
  roleCode: string
  roleName: string
  remark?: string
  status?: number
}

export interface MenuPayload {
  parentId?: number | null
  menuName: string
  menuType: string
  routePath: string
  component?: string
  icon?: string
  permCode?: string
  sortNo?: number
  visible?: number
  status?: number
}

export function fetchAdminUsers(params: {
  keyword?: string
  roleId?: number
  page: number
  size: number
}) {
  return http.get<ApiResult<AdminUserPage>>('/admin/users', { params })
}

export function updateAdminUser(id: number, payload: Record<string, string>) {
  return http.put<ApiResult<void>>(`/admin/users/${id}`, payload)
}

export interface RoleAssignment {
  roleId: number
  orgId?: number | null
}

export function assignUserRoles(id: number, assignments: RoleAssignment[]) {
  return http.put<ApiResult<void>>(`/admin/users/${id}/roles`, { assignments })
}

export function fetchAdminRoles() {
  return http.get<ApiResult<AdminRole[]>>('/admin/roles')
}

export function fetchAdminMenus() {
  return http.get<ApiResult<AdminMenuNode[]>>('/admin/menus')
}

export function fetchRoleMenuIds(roleId: number) {
  return http.get<ApiResult<number[]>>(`/admin/roles/${roleId}/menus`)
}

export function assignRoleMenus(roleId: number, menuIds: number[]) {
  return http.put<ApiResult<void>>(`/admin/roles/${roleId}/menus`, { menuIds })
}

export function createAdminRole(payload: RolePayload) {
  return http.post<ApiResult<AdminRole>>('/admin/roles', payload)
}

export function updateAdminRole(id: number, payload: RolePayload) {
  return http.put<ApiResult<AdminRole>>(`/admin/roles/${id}`, payload)
}

export function deleteAdminRole(id: number) {
  return http.delete<ApiResult<boolean>>(`/admin/roles/${id}`)
}

export function createAdminMenu(payload: MenuPayload) {
  return http.post<ApiResult<AdminMenuNode>>('/admin/menus', payload)
}

export function updateAdminMenu(id: number, payload: MenuPayload) {
  return http.put<ApiResult<AdminMenuNode>>(`/admin/menus/${id}`, payload)
}

export function deleteAdminMenu(id: number) {
  return http.delete<ApiResult<boolean>>(`/admin/menus/${id}`)
}

export interface CreateUserPayload {
  studentNo?: string
  workNo?: string
  realName: string
  password?: string
  roleIds: number[]
  major?: string
  grade?: string
  className?: string
  enrollmentYear?: string
  studentStatus?: string
  difficultyLevel?: string
  orgId?: string
  counselorId?: string
  phone?: string
  email?: string
}

export interface CreateUserResult {
  id: number
  account: string
  realName: string
  initialPassword: string
}

export function createAdminUser(payload: CreateUserPayload) {
  return http.post<ApiResult<CreateUserResult>>('/admin/users', payload)
}

export interface StaffOption {
  id: number
  realName?: string | null
  workNo?: string | null
}

export function fetchStaffs() {
  return http.get<ApiResult<StaffOption[]>>('/admin/users/staff')
}

export interface AdminOrg {
  id: number
  parentId?: number | null
  orgName: string
  orgType: number
  sortNo?: number
  status: number
}

export function fetchAdminOrgs() {
  return http.get<ApiResult<AdminOrg[]>>('/admin/orgs')
}

export interface OrgPayload {
  orgName: string
  orgType: number
  parentId?: number | null
  sortNo?: number
  status?: number
}

export function createAdminOrg(payload: OrgPayload) {
  return http.post<ApiResult<AdminOrg>>('/admin/orgs', payload)
}

export function updateAdminOrg(id: number, payload: OrgPayload) {
  return http.put<ApiResult<AdminOrg>>(`/admin/orgs/${id}`, payload)
}

export function deleteAdminOrg(id: number) {
  return http.delete<ApiResult<boolean>>(`/admin/orgs/${id}`)
}
