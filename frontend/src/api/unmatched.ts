import http from './http'
import type { ApiResult } from '@/types/api'

export interface UnmatchedRow {
  id: number
  question: string
  reason: number
  reasonText: string
  occurCount: number
  firstSeenAt: string
  lastSeenAt: string
  status: number
  statusText: string
  handleNote?: string | null
  handledBy?: number | null
  handlerName?: string | null
}

export interface UnmatchedPage {
  records: UnmatchedRow[]
  total: number
  size: number
  current: number
}

export interface UnmatchedSummary {
  pending: number
  handled: number
  ignored: number
  totalCount: number
  totalOccur: number
}

export function fetchUnmatchedQuestions(params: {
  status?: number
  keyword?: string
  page: number
  size: number
}) {
  return http.get<ApiResult<UnmatchedPage>>('/admin/unmatched/questions', { params })
}

export function fetchUnmatchedSummary() {
  return http.get<ApiResult<UnmatchedSummary>>('/admin/unmatched/summary')
}

export function handleUnmatched(id: number, status: number, note?: string) {
  return http.post<ApiResult<void>>(`/admin/unmatched/questions/${id}/handle`, null, {
    params: { status, note }
  })
}

export function reopenUnmatched(id: number) {
  return http.post<ApiResult<void>>(`/admin/unmatched/questions/${id}/reopen`)
}
