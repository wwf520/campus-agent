import http from './http'
import type { ApiResult } from '@/types/api'

export interface AgentApiKeyState {
  hasKey: boolean
  masked: string
  source: 'db' | 'env' | 'none'
  overridden: boolean
}

export interface AgentProviderView {
  code: string
  label: string
  description: string
  baseUrl: string
  chatModel: string
  temperature: number
  apiKey: AgentApiKeyState
  overridden: boolean
}

export interface AgentEmbeddingView {
  baseUrl: string
  model: string
  dimension: number
  apiKey: AgentApiKeyState
  overridden: boolean
}

export interface AgentRerankView {
  enabled: boolean
  baseUrl: string
  model: string
  maxDocChars: number
  apiKey: AgentApiKeyState
  overridden: boolean
}

export interface AgentGuardView {
  enabled: boolean
  minRerankScore: number
  minVectorScore: number
  minBm25Score: number
  overridden: boolean
}

export interface AgentRetrievalView {
  recallSize: number
  rrfK: number
  rerankCandidates: number
  defaultTopK: number
  overridden: boolean
}

export interface AgentPromptView {
  key: string
  name: string
  scene: string
  description: string
  placeholders: string[]
  text: string
  defaultText: string
  customized: boolean
  updatedAt?: string | null
  updatedByName?: string | null
}

export interface AgentConfigMeta {
  activeProvider: string
  activeModel: string
  overriddenCount: number
  promptCustomizedCount: number
  lastUpdatedAt?: string | null
  lastUpdatedByName?: string | null
}

export interface AgentConfigView {
  provider: string
  providers: AgentProviderView[]
  embedding: AgentEmbeddingView
  rerank: AgentRerankView
  guard: AgentGuardView
  retrieval: AgentRetrievalView
  prompts: AgentPromptView[]
  meta: AgentConfigMeta
}

export interface AgentApiKeyInput {
  apiKey?: string
  clearApiKey?: boolean
}

export interface AgentSettingsPayload {
  provider?: string
  providers?: Record<string, { baseUrl?: string; chatModel?: string; temperature?: number } & AgentApiKeyInput>
  embedding?: { baseUrl?: string; model?: string } & AgentApiKeyInput
  rerank?: { enabled?: boolean; baseUrl?: string; model?: string } & AgentApiKeyInput
  guard?: { enabled?: boolean; minRerankScore?: number; minVectorScore?: number; minBm25Score?: number }
  retrieval?: { recallSize?: number; rrfK?: number; rerankCandidates?: number; defaultTopK?: number }
}

export interface AgentTestResult {
  target: string
  ok: boolean
  latencyMs: number
  message: string
}

export type AgentTestTarget = 'chat' | 'embedding' | 'rerank'

export function fetchAgentConfig() {
  return http.get<ApiResult<AgentConfigView>>('/admin/agent-config')
}

export function updateAgentSettings(payload: AgentSettingsPayload) {
  return http.put<ApiResult<AgentConfigView>>('/admin/agent-config', payload)
}

export function updateAgentPrompt(key: string, text: string) {
  return http.put<ApiResult<AgentConfigView>>(`/admin/agent-config/prompts/${encodeURIComponent(key)}`, { text })
}

export function resetAgentPrompt(key: string) {
  return http.delete<ApiResult<AgentConfigView>>(`/admin/agent-config/prompts/${encodeURIComponent(key)}`)
}

export function resetAgentOverrides() {
  return http.delete<ApiResult<AgentConfigView>>('/admin/agent-config/overrides')
}

export function testAgentConnection(target: AgentTestTarget) {
  return http.post<ApiResult<AgentTestResult>>('/admin/agent-config/test', { target }, { timeout: 30000 })
}
