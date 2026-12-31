import http from './http'
import type { ApiResult } from '@/types/api'

export interface ChatSessionRow {
  id: number
  sessionNo: string
  title: string
  messageCount: number
  status: number
  lastActiveAt?: string | null
  createdAt?: string | null
}

export interface ChatMessageRow {
  id: number
  sessionId: number
  role: 'user' | 'assistant' | 'system' | string
  content: string
  intent?: string | null
  referencesJson?: string | null
  retrievalInfo?: string | null
  latencyMs?: number | null
  createdAt?: string | null
}

export function createSession() {
  return http.post<ApiResult<ChatSessionRow>>('/chat/sessions')
}

export function listSessions() {
  return http.get<ApiResult<ChatSessionRow[]>>('/chat/sessions')
}

export function listMessages(sessionId: number) {
  return http.get<ApiResult<ChatMessageRow[]>>(`/chat/sessions/${sessionId}/messages`)
}

export function streamUrl(sessionId: number, question: string, ticket: string) {
  return `/api/v1/chat/stream?sessionId=${sessionId}&question=${encodeURIComponent(question)}&ticket=${encodeURIComponent(ticket)}`
}

export function issueSseTicketApi() {
  return http.post<ApiResult<{ ticket: string }>>('/auth/sse-ticket')
}

export interface ClauseDetail {
  chunkId: number
  documentId: number
  docTitle?: string | null
  docNo?: string | null
  docStatus?: number | null
  chapter?: string | null
  clauseNo?: string | null
  title?: string | null
  content?: string | null
  applicableObject?: string | null
  effectiveDate?: string | null
}

export function fetchClause(chunkId: number) {
  return http.get<ApiResult<ClauseDetail>>(`/kb/chunks/${chunkId}`)
}

export function submitFeedback(messageId: number, rating: 0 | 1, tags?: string, comment?: string) {
  return http.post<ApiResult<boolean>>(`/chat/messages/${messageId}/feedback`, null, {
    params: { rating, tags, comment }
  })
}

export function deleteSession(id: number) {
  return http.delete<ApiResult<void>>(`/chat/sessions/${id}`)
}

