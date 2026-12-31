import http from './http'
import type { ApiResult } from '@/types/api'

export interface BizCategory {
  id: number
  categoryName: string
  icon?: string | null
  sortNo: number
  status: number
}

export interface BizItemRow {
  id: number
  categoryId: number
  itemCode: string
  itemName: string
  summary?: string | null
  applicableDesc?: string | null
  handlerOrgId?: number | null
  timeLimit?: string | null
  expectedDays?: number | null
  onlineAvailable?: number | null
  offlineChannel?: string | null
  detail?: string | null
  matchKeywords?: string | null
  academicYear?: string | null
  version?: number | null
  status: number
  sortNo: number
}

export interface BizItemStep {
  id: number
  itemId: number
  stepNo: number
  stepName: string
  handlerOrgId?: number | null
  handlerType?: number | null
  handlerRoleId?: number | null
  handlerUserId?: number | null
  stepType?: number | null
  handleMode: number
  description?: string | null
  duration?: string | null
}

export interface BizItemMaterial {
  id: number
  itemId: number
  materialName: string
  copies: number
  obtainWay?: string | null
  templateUrl?: string | null
  needSeal: number
  required: number
  offlinePaper?: number
  needUpload?: number
  sortNo: number
}

export interface BizCondition {
  id: number
  itemId: number
  conditionType: string
  operator: string
  valueJson: string
  description?: string | null
}

export interface BizPageResult<T> {
  records: T[]
  total: number
  size: number
  current: number
}

export interface BizItemDetail {
  item: BizItemRow
  steps: BizItemStep[]
  materials: BizItemMaterial[]
  conditions: BizCondition[]
}

export function fetchCategories() {
  return http.get<ApiResult<BizCategory[]>>('/biz/categories')
}

export function fetchItems(params: {
  page: number
  size: number
  keyword?: string
  categoryId?: number
  status?: number
}) {
  return http.get<ApiResult<BizPageResult<BizItemRow>>>('/biz/items', { params })
}

export function fetchItemDetail(id: number) {
  return http.get<ApiResult<BizItemDetail>>(`/biz/items/${id}`)
}

export interface MaterialChecklistItem {
  materialId: number
  name: string
  copies: number
  obtainWay?: string | null
  needSeal: boolean
  required: boolean
  autoCollected: boolean
  offlinePaper?: boolean
  needUpload?: boolean
  status: 'AUTO_COLLECTED' | 'TODO' | string
  source?: string | null
  note?: string | null
}

export interface MaterialAttachmentInfo {
  attachmentId: number
  materialId?: number
  fileName: string
  fileSize: number
  mimeType?: string | null
  uploadedAt?: string | null
}

export interface SubmittedAttachmentRef {
  materialId: number
  attachmentId: number
}

export function uploadMaterialAttachment(itemId: number, materialId: number, file: File) {
  const formData = new FormData()
  formData.append('itemId', String(itemId))
  formData.append('materialId', String(materialId))
  formData.append('file', file)
  return http.post<ApiResult<MaterialAttachmentInfo>>('/biz/material-attachments', formData, {
    timeout: 60000
  })
}

export function deleteMaterialAttachment(attachmentId: number) {
  return http.delete<ApiResult<void>>(`/biz/material-attachments/${attachmentId}`)
}

export function downloadMaterialAttachment(attachmentId: number) {
  return http.get<Blob>(`/biz/material-attachments/${attachmentId}/download`, {
    responseType: 'blob',
    timeout: 60000
  })
}

export interface MaterialChecklistResult {
  itemId: number
  itemName: string
  profile: Record<string, string | null>
  items: MaterialChecklistItem[]
  requiredTotal: number
  autoCollected: number
  todo: number
  progressPercent: number
}

export function fetchChecklist(itemId: number) {
  return http.get<ApiResult<MaterialChecklistResult>>(`/biz/items/${itemId}/checklist`)
}

export interface FormField {
  key: string
  label: string
  type: string
  required: boolean
  readonly: boolean
  placeholder?: string | null
  options: string[]
  prefillValue?: string | null
}

export interface FormDefinition {
  itemId: number
  itemName: string
  prefilledCount: number
  profile: Record<string, string | null>
  fields: FormField[]
}

export function fetchFormDefinition(itemId: number) {
  return http.get<ApiResult<FormDefinition>>(`/biz/items/${itemId}/form`)
}

export interface FormDraft {
  sessionId: number
  itemId: number
  itemCode?: string
  itemName: string
  values: Record<string, string>
  missingFields: string[]
  fieldCount: number
  missingCount: number
  ready: boolean
  path?: string
  chatFilledKeys?: string[]
  providedMaterials?: string[]
}

export function fetchFormDraft(itemId: number, sessionId: number) {
  return http.get<ApiResult<FormDraft | null>>(`/biz/items/${itemId}/form-draft`, { params: { sessionId } })
}

export function clearFormDraft(itemId: number, sessionId: number) {
  return http.delete<ApiResult<boolean>>(`/biz/items/${itemId}/form-draft`, { params: { sessionId } })
}

export function exportFormFile(itemId: number, values: Record<string, string>, format: 'docx' | 'pdf') {
  return http.post(`/biz/items/${itemId}/export`, values, {
    params: { format },
    responseType: 'blob'
  })
}

export function exportChecklistFile(itemId: number, format: 'docx' | 'pdf') {
  return http.get(`/biz/items/${itemId}/checklist/export`, {
    params: { format },
    responseType: 'blob'
  })
}

export interface ApplicationSubmitResult {
  applicationId: number
  appNo: string
  status: number
  statusText: string
  currentStepNo: number
  deadlineDate?: string | null
  itemName: string
  duplicate: boolean
  message: string
}

export function submitApplication(
  itemId: number,
  values: Record<string, string>,
  options?: {
    providedMaterials?: string[]
    attachments?: SubmittedAttachmentRef[]
    sessionId?: number
  }
) {
  return http.post<ApiResult<ApplicationSubmitResult>>(`/biz/items/${itemId}/applications`, {
    values,
    providedMaterials: options?.providedMaterials ?? [],
    attachments: options?.attachments ?? [],
    sessionId: options?.sessionId
  })
}

export interface ApplicationAction {
  code: number
  label: string
}

export interface MyApplicationRow {
  applicationId: number
  appNo: string
  itemId: number
  itemName?: string | null
  status: number
  statusText: string
  currentStepNo: number
  totalSteps: number
  progressPercent: number
  submittedAt?: string | null
  deadlineDate?: string | null
  updatedAt?: string | null
  rejectReason?: string | null
  userId?: number | null
  applicantName?: string | null
  applicantNo?: string | null
  college?: string | null
  major?: string | null
  grade?: string | null
  className?: string | null
  allowedActions: ApplicationAction[]
  myAction?: number
  myStatusText?: string
  myHandledAt?: string | null
  myStepNo?: number | null
}

export interface MyApplicationPage {
  records: MyApplicationRow[]
  total: number
  size: number
  current: number
}

export interface TimelineEvent {
  type: string
  title: string
  description?: string | null
  time?: string | null
  stepNo?: number | null
}

export interface SubmittedFormField {
  key: string
  label: string
  value: string
  type?: string
}

export interface SubmittedMaterial {
  materialId: number
  name: string
  copies: number
  needSeal: boolean
  required: boolean
  autoCollected: boolean
  declared: boolean
  offlinePaper?: boolean
  needUpload?: boolean
  attachments?: MaterialAttachmentInfo[]
  source?: string | null
  state: 'AUTO_COLLECTED' | 'DECLARED' | 'MISSING' | string
  confirmStatus?: number
  confirmStatusText?: string
  confirmRemark?: string | null
  confirmedBy?: string | null
  confirmedAt?: string | null
}

export interface MaterialConfirmResult {
  applicationId: number
  materialId: number
  name: string
  status: number
  statusText: string
  remark?: string | null
  confirmedBy?: string | null
  confirmedAt?: string | null
  message: string
}

export function confirmApplicationMaterial(
  applicationId: number,
  materialId: number,
  status: 1 | 2,
  remark?: string
) {
  return http.post<ApiResult<MaterialConfirmResult>>(
    `/biz/applications/${applicationId}/materials/${materialId}/confirm`,
    null,
    { params: { status, remark } }
  )
}

export interface ApplicationTimeline {
  applicationId: number
  appNo: string
  itemId: number
  itemName?: string | null
  status: number
  statusText: string
  currentStepNo?: number | null
  submittedAt?: string | null
  deadlineDate?: string | null
  finishedAt?: string | null
  updatedAt?: string | null
  rejectReason?: string | null
  applicantName?: string | null
  applicantNo?: string | null
  submittedFrom?: string | null
  formFields?: SubmittedFormField[]
  materials?: SubmittedMaterial[]
  steps: BizItemStep[]
  allowedActions: ApplicationAction[]
  events: TimelineEvent[]
}

export interface ReminderRow {
  id: number
  applicationId: number
  reminderType: string
  typeText: string
  content: string
  remindAt: string
  status: number
  statusText: string
  sentAt?: string | null
  createdAt?: string | null
}

export interface WorkflowActionResult {
  applicationId: number
  appNo: string
  action: number
  actionLabel: string
  status: number
  statusText: string
  currentStepNo: number
  message: string
}

export interface ApplicationListFilters {
  keyword?: string
  college?: number
  major?: string
  grade?: string
  className?: string
}

export interface ApplicationFilterOptions {
  colleges: Array<{ id: number; orgName: string }>
  majors: string[]
  grades: string[]
  classNames: string[]
}

export function fetchApplicationFilterOptions() {
  return http.get<ApiResult<ApplicationFilterOptions>>('/biz/applications/filter-options')
}

export function fetchMyApplications(params: ApplicationListFilters & {
  status?: number
  page: number
  size: number
}) {
  return http.get<ApiResult<MyApplicationPage>>('/biz/applications', { params })
}

export function fetchApplicationTimeline(id: number) {
  return http.get<ApiResult<ApplicationTimeline>>(`/biz/applications/${id}/timeline`)
}

export function fetchReminders(params: { applicationId?: number; unreadOnly?: boolean }) {
  return http.get<ApiResult<ReminderRow[]>>('/biz/reminders', { params })
}

export function fetchUnreadReminderCount() {
  return http.get<ApiResult<{ unread: number }>>('/biz/reminders/unread-count')
}

export function markReminderRead(id: number) {
  return http.post<ApiResult<void>>(`/biz/reminders/${id}/read`)
}

export function withdrawApplication(id: number) {
  return http.post<ApiResult<WorkflowActionResult>>(`/biz/applications/${id}/withdraw`)
}

export function resubmitApplication(id: number) {
  return http.post<ApiResult<WorkflowActionResult>>(`/biz/applications/${id}/resubmit`)
}

export interface BizCompletenessCheck {
  key: string
  label: string
  ok: boolean
  hint: string
}

export interface BizCompleteness {
  itemId: number
  itemName: string
  percent: number
  okCount: number
  total: number
  checks: BizCompletenessCheck[]
  missing: string[]
}

export function fetchCompleteness(itemId: number) {
  return http.get<ApiResult<BizCompleteness>>(`/biz/items/${itemId}/completeness`)
}

export function createCategory(payload: Partial<BizCategory>) {
  return http.post<ApiResult<BizCategory>>('/biz/categories', payload)
}

export function updateCategory(id: number, payload: Partial<BizCategory>) {
  return http.put<ApiResult<BizCategory>>(`/biz/categories/${id}`, payload)
}

export function deleteCategory(id: number) {
  return http.delete<ApiResult<boolean>>(`/biz/categories/${id}`)
}

export function createItem(payload: Partial<BizItemRow> & { itemCode: string; itemName: string; categoryId: number }) {
  return http.post<ApiResult<BizItemRow>>('/biz/items', payload)
}

export function updateItem(id: number, payload: Partial<BizItemRow>) {
  return http.put<ApiResult<BizItemRow>>(`/biz/items/${id}`, payload)
}

export function deleteItem(id: number) {
  return http.delete<ApiResult<boolean>>(`/biz/items/${id}`)
}

export function createStep(itemId: number, payload: Partial<BizItemStep>) {
  return http.post<ApiResult<BizItemStep>>(`/biz/items/${itemId}/steps`, payload)
}

export function updateStep(stepId: number, payload: Partial<BizItemStep>) {
  return http.put<ApiResult<BizItemStep>>(`/biz/items/steps/${stepId}`, payload)
}

export function deleteStep(stepId: number) {
  return http.delete<ApiResult<boolean>>(`/biz/items/steps/${stepId}`)
}

export function createMaterial(itemId: number, payload: Partial<BizItemMaterial>) {
  return http.post<ApiResult<BizItemMaterial>>(`/biz/items/${itemId}/materials`, payload)
}

export function updateMaterial(materialId: number, payload: Partial<BizItemMaterial>) {
  return http.put<ApiResult<BizItemMaterial>>(`/biz/items/materials/${materialId}`, payload)
}

export function deleteMaterial(materialId: number) {
  return http.delete<ApiResult<boolean>>(`/biz/items/materials/${materialId}`)
}

export function createCondition(itemId: number, payload: Partial<BizCondition>) {
  return http.post<ApiResult<BizCondition>>(`/biz/items/${itemId}/conditions`, payload)
}

export function updateCondition(conditionId: number, payload: Partial<BizCondition>) {
  return http.put<ApiResult<BizCondition>>(`/biz/items/conditions/${conditionId}`, payload)
}

export function deleteCondition(conditionId: number) {
  return http.delete<ApiResult<boolean>>(`/biz/items/conditions/${conditionId}`)
}

export function deleteApplication(id: number) {
  return http.delete<ApiResult<void>>(`/biz/applications/${id}`)
}

export function fetchPendingApplications(params: ApplicationListFilters & { page: number; size: number }) {
  return http.get<ApiResult<MyApplicationPage>>('/biz/applications/pending', { params })
}

export function fetchHandledApplications(params: ApplicationListFilters & {
  action?: number
  page: number
  size: number
}) {
  return http.get<ApiResult<MyApplicationPage>>('/biz/applications/handled', { params })
}

export function approveApplication(id: number, remark?: string) {
  return http.post<ApiResult<WorkflowActionResult>>(`/biz/applications/${id}/approve`, null, {
    params: { remark }
  })
}

export function rejectApplication(id: number, remark: string) {
  return http.post<ApiResult<WorkflowActionResult>>(`/biz/applications/${id}/reject`, null, {
    params: { remark }
  })
}

export interface DocxTemplateField {
  key: string
  label: string
  type: string
  loc: string
}

export interface DocxTemplateInfo {
  configured: boolean
  fields: DocxTemplateField[]
}

export function uploadItemTemplate(itemId: number, file: File) {
  const form = new FormData()
  form.append('file', file)
  return http.post<ApiResult<{ fileName: string; fieldCount: number; fields: DocxTemplateField[] }>>(
    `/biz/items/${itemId}/template`,
    form,
    { headers: { 'Content-Type': 'multipart/form-data' } }
  )
}

export function fetchItemTemplate(itemId: number) {
  return http.get<ApiResult<DocxTemplateInfo>>(`/biz/items/${itemId}/template`)
}

export function deleteItemTemplate(itemId: number) {
  return http.delete<ApiResult<void>>(`/biz/items/${itemId}/template`)
}

export function fillItemTemplate(itemId: number, values: Record<string, string>) {
  return http.post(`/biz/items/${itemId}/template/fill`, values, { responseType: 'blob' })
}
