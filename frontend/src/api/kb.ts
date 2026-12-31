import http from './http'
import type { ApiResult } from '@/types/api'

export interface KbDocumentRow {
  id: number
  title: string
  docNo?: string | null
  category?: string | null
  academicYear?: string | null
  educationLevel?: string | null
  college?: string | null
  applicableObject?: string | null
  version: string
  status: number
  chunkCount: number
  effectiveDate?: string | null
  publishedAt?: string | null
  createdAt?: string | null
}

export interface PageResult<T> {
  records: T[]
  total: number
  size: number
  current: number
}

export interface KbPreviewChunk {
  chapter?: string | null
  clauseNo?: string | null
  title?: string | null
  content?: string | null
  applicableObject?: string | null
  effectiveDate?: string | null
}

export interface KbPreviewResult {
  fileName: string
  charCount: number
  chunkCount: number
  chunks: KbPreviewChunk[]
}

export interface KbIngestResult {
  documentId: number
  chunkCount: number
  vectorSuccess: number
  vectorFailed: number
  esSuccess: number
  esFailed: number
}

export interface KnowledgeLifecycleResult {
  documentId: number
  status: string
  offlinedDocumentIds: number[]
  chunkCount: number
  embeddingWritten: number
  embeddingFailed: number
  esIndexed: number
}

export interface HybridHit {
  chunkId: number
  documentId: number
  chapter?: string | null
  clauseNo?: string | null
  title?: string | null
  applicableObject?: string | null
  content?: string | null
  vectorRank: number
  bm25Rank: number
  vectorScore: number
  bm25Score: number
  rrfScore: number
  rerankScore?: number | null
  rank: number
}

export interface HybridRetrievalResult {
  query: string
  recallSize: number
  vectorHitCount: number
  bm25HitCount: number
  filter: {
    academicYear?: string | null
    educationLevel?: string | null
    college?: string | null
    applicableObject?: string | null
  }
  rerankApplied: boolean
  hits: HybridHit[]
}

export interface IngestMeta {
  title: string
  docNo?: string
  category?: string
  academicYear?: string
  educationLevel?: string
  college?: string
  applicableObject?: string
  effectiveDate?: string
  version?: string
}

export function fetchDocuments(params: {
  page: number
  size: number
  keyword?: string
  status?: number
}) {
  return http.get<ApiResult<PageResult<KbDocumentRow>>>('/kb/documents', { params })
}

export function previewDocument(file: File) {
  const form = new FormData()
  form.append('file', file)
  return http.post<ApiResult<KbPreviewResult>>('/kb/preview', form)
}

export function ingestDocument(file: File, meta: IngestMeta) {
  const form = new FormData()
  form.append('file', file)
  Object.entries(meta).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') {
      form.append(key, String(value))
    }
  })
  return http.post<ApiResult<KbIngestResult>>('/kb/documents/ingest', form)
}

export function approveDocument(id: number) {
  return http.post<ApiResult<KnowledgeLifecycleResult>>(`/kb/documents/${id}/approve`)
}

export function offlineDocument(id: number) {
  return http.post<ApiResult<KnowledgeLifecycleResult>>(`/kb/documents/${id}/offline`)
}

export function hybridSearch(params: {
  query: string
  topK?: number
  academicYear?: string
  educationLevel?: string
  college?: string
  applicableObject?: string
}) {
  return http.get<ApiResult<HybridRetrievalResult>>('/kb/retrieval/hybrid', { params })
}

export interface BrowseDocument {
  id: number
  title: string
  docNo?: string | null
  category?: string | null
  academicYear?: string | null
  educationLevel?: string | null
  college?: string | null
  applicableObject?: string | null
  effectiveDate?: string | null
  chunkCount?: number | null
}

export interface BrowseChunk {
  id: number
  chapter?: string | null
  clauseNo?: string | null
  title?: string | null
  content: string
  applicableObject?: string | null
  effectiveDate?: string | null
}

export interface BrowseDetail {
  document: BrowseDocument
  chunks: BrowseChunk[]
}

export function fetchBrowseDocuments(params: { page: number; size: number; keyword?: string }) {
  return http.get<ApiResult<PageResult<BrowseDocument>>>('/kb/browse/documents', { params })
}

export function fetchBrowseChunks(documentId: number) {
  return http.get<ApiResult<BrowseDetail>>(`/kb/browse/documents/${documentId}/chunks`)
}
