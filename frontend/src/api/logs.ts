import http from './http'
import type { ApiResult } from '@/types/api'

export interface QaLogRow {
  id: number
  sessionId?: number | null
  messageId?: number | null
  question: string
  rewrittenQuestion?: string | null
  intent?: string | null
  intentText: string
  answerStatus: number
  answerStatusText: string
  topScore?: number | null
  latencyMs?: number | null
  createdAt?: string | null
  feedbackRating?: number | null
  feedbackComment?: string | null
}

export interface QaLogPage {
  records: QaLogRow[]
  total: number
  size: number
  current: number
}

export interface QaLogDetail extends QaLogRow {
  userId?: number | null
  topChunks: Array<{
    chunkId?: number
    rank?: number
    vectorRank?: number
    bm25Rank?: number
    rrfScore?: number
    rerankScore?: number
  }>
  answerSnippet?: string | null
  references: Array<{ chunkId?: number; docTitle?: string; clauseNo?: string }>
  feedback?: { rating: number; tags?: string | null; comment?: string | null; createdAt?: string } | null
}

export interface FeedbackRow {
  id: number
  messageId?: number | null
  sessionId?: number | null
  rating: number
  ratingText: string
  tags?: string | null
  comment?: string | null
  createdAt?: string | null
  messageSnippet?: string | null
}

export interface FeedbackPage {
  records: FeedbackRow[]
  total: number
  size: number
  current: number
}

export interface EvalBatch {
  batchNo: string
  lastAt?: string | null
  schemes: Array<{
    scheme: string
    schemeText: string
    cases: number
    hitRate?: number | null
    avgLatencyMs?: number | null
  }>
}

export function fetchQaLogs(params: {
  answerStatus?: number
  intent?: string
  keyword?: string
  page: number
  size: number
}) {
  return http.get<ApiResult<QaLogPage>>('/admin/logs/qa', { params })
}

export function fetchQaLogDetail(id: number) {
  return http.get<ApiResult<QaLogDetail>>(`/admin/logs/qa/${id}`)
}

export function fetchFeedbackLogs(params: { rating?: number; page: number; size: number }) {
  return http.get<ApiResult<FeedbackPage>>('/admin/logs/feedback', { params })
}

export function fetchEvalBatches() {
  return http.get<ApiResult<EvalBatch[]>>('/admin/logs/eval/batches')
}
