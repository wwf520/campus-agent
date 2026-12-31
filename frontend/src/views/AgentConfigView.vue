<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import ApiKeyInput from '@/components/ApiKeyInput.vue'
import {
  fetchAgentConfig,
  resetAgentOverrides,
  resetAgentPrompt,
  testAgentConnection,
  updateAgentPrompt,
  updateAgentSettings,
  type AgentConfigView,
  type AgentPromptView,
  type AgentSettingsPayload,
  type AgentTestResult,
  type AgentTestTarget
} from '@/api/agentConfig'

interface ProviderForm {
  baseUrl: string
  chatModel: string
  temperature: number
  apiKey: string
  clearApiKey: boolean
}

interface KeyForm {
  apiKey: string
  clearApiKey: boolean
}

const route = useRoute()
const initialTab = typeof route.query.tab === 'string' ? route.query.tab : ''
const activeTab = ref(['model', 'strategy', 'prompts'].includes(initialTab) ? initialTab : 'model')
const loading = ref(false)
const savingModel = ref(false)
const savingStrategy = ref(false)
const savingPrompt = ref(false)
const resetting = ref(false)
const config = ref<AgentConfigView | null>(null)

const modelForm = reactive({
  provider: '',
  providers: {} as Record<string, ProviderForm>,
  embedding: { baseUrl: '', model: '', apiKey: '', clearApiKey: false } as { baseUrl: string; model: string } & KeyForm,
  rerank: { enabled: true, baseUrl: '', model: '', apiKey: '', clearApiKey: false } as
    { enabled: boolean; baseUrl: string; model: string } & KeyForm
})

const strategyForm = reactive({
  guard: { enabled: true, minRerankScore: 0.05, minVectorScore: 0.35, minBm25Score: 3 },
  retrieval: { recallSize: 20, rrfK: 60, rerankCandidates: 20, defaultTopK: 5 }
})

const selectedPromptKey = ref('')
const promptDraft = ref('')
const defaultDialog = reactive({ visible: false, name: '', text: '' })
const testStates = reactive<Record<AgentTestTarget, { loading: boolean; result: AgentTestResult | null }>>({
  chat: { loading: false, result: null },
  embedding: { loading: false, result: null },
  rerank: { loading: false, result: null }
})

const providers = computed(() => config.value?.providers ?? [])
const activeProviderView = computed(() => providers.value.find((item) => item.code === config.value?.provider))
const activeProviderCard = computed(() => providers.value.find((item) => item.code === modelForm.provider))
const selectedPrompt = computed<AgentPromptView | undefined>(() =>
  config.value?.prompts.find((item) => item.key === selectedPromptKey.value)
)
const promptDirty = computed(() => !!selectedPrompt.value && promptDraft.value !== selectedPrompt.value.text)
const promptTooLong = computed(() => promptDraft.value.length > 8000)
const canSavePrompt = computed(() => promptDirty.value && promptDraft.value.trim().length > 0 && !promptTooLong.value)

function providerForm(code: string): ProviderForm {
  return modelForm.providers[code]
}

function syncModelForm(view: AgentConfigView) {
  modelForm.provider = view.provider
  const providersForm: Record<string, ProviderForm> = {}
  view.providers.forEach((item) => {
    providersForm[item.code] = {
      baseUrl: item.baseUrl || '',
      chatModel: item.chatModel || '',
      temperature: item.temperature ?? 0.2,
      apiKey: '',
      clearApiKey: false
    }
  })
  modelForm.providers = providersForm
  modelForm.embedding = {
    baseUrl: view.embedding.baseUrl || '',
    model: view.embedding.model || '',
    apiKey: '',
    clearApiKey: false
  }
  modelForm.rerank = {
    enabled: view.rerank.enabled,
    baseUrl: view.rerank.baseUrl || '',
    model: view.rerank.model || '',
    apiKey: '',
    clearApiKey: false
  }
}

function syncStrategyForm(view: AgentConfigView) {
  strategyForm.guard = {
    enabled: view.guard.enabled,
    minRerankScore: view.guard.minRerankScore,
    minVectorScore: view.guard.minVectorScore,
    minBm25Score: view.guard.minBm25Score
  }
  strategyForm.retrieval = {
    recallSize: view.retrieval.recallSize,
    rrfK: view.retrieval.rrfK,
    rerankCandidates: view.retrieval.rerankCandidates,
    defaultTopK: view.retrieval.defaultTopK
  }
}

function applyConfig(view: AgentConfigView, syncPromptDraft = false) {
  config.value = view
  syncModelForm(view)
  syncStrategyForm(view)
  if (!view.prompts.some((item) => item.key === selectedPromptKey.value)) {
    selectedPromptKey.value = view.prompts[0]?.key ?? ''
  }
  if (syncPromptDraft) {
    promptDraft.value = view.prompts.find((item) => item.key === selectedPromptKey.value)?.text ?? ''
  }
}

function clearTestResults() {
  ;(Object.keys(testStates) as AgentTestTarget[]).forEach((key) => {
    testStates[key].result = null
  })
}

async function load(notify = false) {
  loading.value = true
  try {
    const response = await fetchAgentConfig()
    applyConfig(response.data.data, true)
    clearTestResults()
    if (notify) ElMessage.success('配置已刷新')
  } finally {
    loading.value = false
  }
}

function selectPrompt(key: string) {
  if (key === selectedPromptKey.value) return
  selectedPromptKey.value = key
  promptDraft.value = selectedPrompt.value?.text ?? ''
}

function keyPayload(form: KeyForm): { apiKey?: string; clearApiKey?: boolean } {
  const value = form.apiKey.trim()
  if (value) return { apiKey: value }
  if (form.clearApiKey) return { clearApiKey: true }
  return {}
}

async function saveModel() {
  const view = config.value
  if (!view) return
  if (!modelForm.provider) {
    ElMessage.warning('请选择当前对话模型服务')
    return
  }
  const providersPayload: NonNullable<AgentSettingsPayload['providers']> = {}
  for (const item of view.providers) {
    const form = modelForm.providers[item.code]
    if (!form) continue
    const baseUrl = form.baseUrl.trim()
    const chatModel = form.chatModel.trim()
    const temperature = Number(form.temperature)
    if (!baseUrl || !chatModel) {
      ElMessage.warning(`请完整填写 ${item.label} 的接口地址与模型名称`)
      return
    }
    if (!Number.isFinite(temperature) || temperature < 0 || temperature > 2) {
      ElMessage.warning(`${item.label} 的温度需为 0 ~ 2 之间的数字`)
      return
    }
    providersPayload[item.code] = { baseUrl, chatModel, temperature: Number(temperature.toFixed(2)), ...keyPayload(form) }
  }
  if (!modelForm.embedding.baseUrl.trim() || !modelForm.embedding.model.trim()) {
    ElMessage.warning('请完整填写向量模型的接口地址与模型名称')
    return
  }
  if (!modelForm.rerank.baseUrl.trim() || !modelForm.rerank.model.trim()) {
    ElMessage.warning('请完整填写重排模型的接口地址与模型名称')
    return
  }
  const payload: AgentSettingsPayload = {
    provider: modelForm.provider,
    providers: providersPayload,
    embedding: {
      baseUrl: modelForm.embedding.baseUrl.trim(),
      model: modelForm.embedding.model.trim(),
      ...keyPayload(modelForm.embedding)
    },
    rerank: {
      enabled: modelForm.rerank.enabled,
      baseUrl: modelForm.rerank.baseUrl.trim(),
      model: modelForm.rerank.model.trim(),
      ...keyPayload(modelForm.rerank)
    }
  }
  savingModel.value = true
  try {
    const response = await updateAgentSettings(payload)
    applyConfig(response.data.data)
    clearTestResults()
    ElMessage.success('模型配置已保存并即时生效')
  } finally {
    savingModel.value = false
  }
}

async function saveStrategy() {
  const guard = strategyForm.guard
  const retrieval = strategyForm.retrieval
  const values = [
    guard.minRerankScore,
    guard.minVectorScore,
    guard.minBm25Score,
    retrieval.recallSize,
    retrieval.rrfK,
    retrieval.rerankCandidates,
    retrieval.defaultTopK
  ]
  if (values.some((value) => value === null || value === undefined || !Number.isFinite(Number(value)))) {
    ElMessage.warning('请完整填写所有策略参数')
    return
  }
  const payload: AgentSettingsPayload = {
    guard: {
      enabled: guard.enabled,
      minRerankScore: Number(guard.minRerankScore),
      minVectorScore: Number(guard.minVectorScore),
      minBm25Score: Number(guard.minBm25Score)
    },
    retrieval: {
      recallSize: Number(retrieval.recallSize),
      rrfK: Number(retrieval.rrfK),
      rerankCandidates: Number(retrieval.rerankCandidates),
      defaultTopK: Number(retrieval.defaultTopK)
    }
  }
  savingStrategy.value = true
  try {
    const response = await updateAgentSettings(payload)
    applyConfig(response.data.data)
    ElMessage.success('检索与问答策略已保存并即时生效')
  } finally {
    savingStrategy.value = false
  }
}

async function savePrompt() {
  const prompt = selectedPrompt.value
  if (!prompt) return
  if (!promptDraft.value.trim()) {
    ElMessage.warning('提示词内容不能为空')
    return
  }
  if (promptTooLong.value) {
    ElMessage.warning('提示词过长（最多 8000 字）')
    return
  }
  savingPrompt.value = true
  try {
    const response = await updateAgentPrompt(prompt.key, promptDraft.value)
    applyConfig(response.data.data, true)
    ElMessage.success(`「${prompt.name}」已保存，下一条对话即生效`)
  } finally {
    savingPrompt.value = false
  }
}

async function restorePrompt() {
  const prompt = selectedPrompt.value
  if (!prompt) return
  try {
    await ElMessageBox.confirm(`确定将「${prompt.name}」恢复为内置默认提示词吗？`, '恢复默认提示词', {
      type: 'warning',
      confirmButtonText: '恢复默认',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }
  savingPrompt.value = true
  try {
    const response = await resetAgentPrompt(prompt.key)
    applyConfig(response.data.data, true)
    ElMessage.success('已恢复默认提示词')
  } finally {
    savingPrompt.value = false
  }
}

function showDefaultPrompt() {
  const prompt = selectedPrompt.value
  if (!prompt) return
  defaultDialog.name = prompt.name
  defaultDialog.text = prompt.defaultText
  defaultDialog.visible = true
}

async function resetAll() {
  try {
    await ElMessageBox.confirm(
      '将清除所有页面自定义的模型参数、API Key、检索与拒答阈值及提示词，全部恢复为服务器环境变量与内置默认值。此操作不可撤销，是否继续？',
      '恢复全部默认配置',
      { type: 'warning', confirmButtonText: '恢复全部默认', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  resetting.value = true
  try {
    const response = await resetAgentOverrides()
    applyConfig(response.data.data, true)
    clearTestResults()
    ElMessage.success('已恢复全部默认配置')
  } finally {
    resetting.value = false
  }
}

async function runTest(target: AgentTestTarget) {
  const state = testStates[target]
  state.loading = true
  state.result = null
  try {
    const response = await testAgentConnection(target)
    state.result = response.data.data
  } catch {
    // 错误提示由 HTTP 拦截器统一处理
  } finally {
    state.loading = false
  }
}

onMounted(() => load())
</script>

<template>
  <section v-loading="loading" class="agent-page">
    <div class="page-head">
      <div>
        <h1>Agent 配置</h1>
        <p class="sub">统一配置大模型服务、API Key、检索与拒答策略以及各场景提示词；保存后即时生效，无需重启服务。</p>
      </div>
      <div class="head-actions">
        <el-button :loading="loading" @click="load(true)">刷新</el-button>
        <el-button type="danger" plain :loading="resetting" :disabled="!config" @click="resetAll">恢复全部默认</el-button>
      </div>
    </div>

    <template v-if="config">
      <div class="summary-grid">
        <div class="card summary-card">
          <span class="label">当前对话模型</span>
          <strong>{{ activeProviderView?.label || config.provider }}</strong>
          <span class="muted">{{ config.meta.activeModel || '—' }}</span>
        </div>
        <div class="card summary-card">
          <span class="label">向量模型</span>
          <strong>{{ config.embedding.model }}</strong>
          <span class="muted">
            {{ config.embedding.dimension }} 维 · {{ config.embedding.apiKey.hasKey ? '已配置 Key' : '未配置 Key' }}
          </span>
        </div>
        <div class="card summary-card">
          <span class="label">重排模型</span>
          <strong>{{ config.rerank.enabled ? config.rerank.model : '已停用' }}</strong>
          <span class="muted">
            {{ config.rerank.enabled ? (config.rerank.apiKey.hasKey ? '已配置 Key' : '未配置 Key') : '检索按 RRF 融合顺序返回' }}
          </span>
        </div>
        <div class="card summary-card">
          <span class="label">自定义覆盖项</span>
          <strong>{{ config.meta.overriddenCount }} 项</strong>
          <span class="muted">
            提示词 {{ config.meta.promptCustomizedCount }} 个<template v-if="config.meta.lastUpdatedAt"> · 最近 {{ config.meta.lastUpdatedAt }}</template>
          </span>
        </div>
      </div>

      <el-alert type="info" :closable="false" show-icon class="notice">
        <template #title>
          页面保存的配置会覆盖服务器环境变量（app.env）并即时生效；API Key 加密存储且仅展示掩码，留空表示保持不变，点击「清除自定义」可回退环境变量值。向量维度须与向量表一致，不支持在页面修改。
        </template>
      </el-alert>

      <el-tabs v-model="activeTab" class="agent-tabs">
        <el-tab-pane label="模型与密钥" name="model">
          <div class="card section-card">
            <div class="section-head">
              <div>
                <h2>当前对话模型服务</h2>
                <p class="hint">问答、意图识别、槽位抽取、表单字段抽取与工具规划统一使用所选服务。</p>
              </div>
            </div>
            <el-radio-group v-model="modelForm.provider" class="provider-switch">
              <el-radio-button v-for="item in config.providers" :key="item.code" :value="item.code">
                {{ item.label }}
              </el-radio-button>
            </el-radio-group>
          </div>

          <div
            v-if="activeProviderCard"
            :key="activeProviderCard.code"
            class="card section-card provider-card is-active"
          >
            <div class="section-head">
              <div>
                <h2>
                  {{ activeProviderCard.label }}
                  <span class="pill pill--accent">当前使用</span>
                  <span v-if="activeProviderCard.overridden" class="pill">已自定义</span>
                </h2>
                <p class="hint">{{ activeProviderCard.description }}</p>
              </div>
            </div>
            <div class="form-grid">
              <div class="field span-2">
                <label class="field-label">接口地址（Base URL）</label>
                <el-input v-model="providerForm(activeProviderCard.code).baseUrl" placeholder="https://api.example.com/v1" />
              </div>
              <div class="field">
                <label class="field-label">对话模型名称</label>
                <el-input v-model="providerForm(activeProviderCard.code).chatModel" placeholder="例如 qwen-plus" />
              </div>
              <div class="field">
                <label class="field-label">温度（temperature，0 ~ 2）</label>
                <el-input-number
                  v-model="providerForm(activeProviderCard.code).temperature"
                  :min="0"
                  :max="2"
                  :step="0.1"
                  :precision="2"
                  controls-position="right"
                  style="width: 100%"
                />
              </div>
              <div class="field span-2">
                <label class="field-label">API Key</label>
                <ApiKeyInput
                  v-model="providerForm(activeProviderCard.code).apiKey"
                  v-model:clear="providerForm(activeProviderCard.code).clearApiKey"
                  :state="activeProviderCard.apiKey"
                />
              </div>
            </div>
          </div>

          <div class="card section-card">
            <div class="section-head">
              <div>
                <h2>
                  向量模型（Embedding）
                  <span v-if="config.embedding.overridden" class="pill">已自定义</span>
                </h2>
                <p class="hint">用于知识库向量召回；维度须与数据库 kb_chunk_vector 列一致，页面仅展示不可修改。</p>
              </div>
            </div>
            <div class="form-grid">
              <div class="field span-2">
                <label class="field-label">接口地址（Base URL）</label>
                <el-input v-model="modelForm.embedding.baseUrl" placeholder="https://dashscope.aliyuncs.com/compatible-mode/v1" />
              </div>
              <div class="field">
                <label class="field-label">向量模型名称</label>
                <el-input v-model="modelForm.embedding.model" placeholder="text-embedding-v4" />
              </div>
              <div class="field">
                <label class="field-label">向量维度（只读）</label>
                <el-input :model-value="String(config.embedding.dimension)" disabled />
              </div>
              <div class="field span-2">
                <label class="field-label">API Key</label>
                <ApiKeyInput
                  v-model="modelForm.embedding.apiKey"
                  v-model:clear="modelForm.embedding.clearApiKey"
                  :state="config.embedding.apiKey"
                />
              </div>
            </div>
            <div class="test-row">
              <el-button size="small" plain :loading="testStates.embedding.loading" @click="runTest('embedding')">
                测试向量模型
              </el-button>
              <span
                v-if="testStates.embedding.result"
                class="test-result"
                :class="testStates.embedding.result.ok ? 'is-ok' : 'is-fail'"
              >
                {{ testStates.embedding.result.ok ? '连接成功' : '连接失败' }} ·
                {{ testStates.embedding.result.latencyMs }} ms · {{ testStates.embedding.result.message }}
              </span>
            </div>
          </div>

          <div class="card section-card">
            <div class="section-head">
              <div>
                <h2>
                  重排模型（Rerank）
                  <span v-if="config.rerank.overridden" class="pill">已自定义</span>
                </h2>
                <p class="hint">对混合召回候选精排；关闭或调用失败时自动回退 RRF 融合顺序，不阻断检索。</p>
              </div>
              <div class="switch-wrap">
                <el-switch v-model="modelForm.rerank.enabled" />
                <span class="muted">{{ modelForm.rerank.enabled ? '已启用' : '已停用' }}</span>
              </div>
            </div>
            <div class="form-grid">
              <div class="field span-2">
                <label class="field-label">接口地址（Base URL）</label>
                <el-input
                  v-model="modelForm.rerank.baseUrl"
                  placeholder="https://dashscope.aliyuncs.com/api/v1/services/rerank/text-rerank/text-rerank"
                />
              </div>
              <div class="field">
                <label class="field-label">重排模型名称</label>
                <el-input v-model="modelForm.rerank.model" placeholder="gte-rerank-v2" />
              </div>
              <div class="field">
                <label class="field-label">单文档截断字符数（只读）</label>
                <el-input :model-value="String(config.rerank.maxDocChars)" disabled />
              </div>
              <div class="field span-2">
                <label class="field-label">API Key</label>
                <ApiKeyInput
                  v-model="modelForm.rerank.apiKey"
                  v-model:clear="modelForm.rerank.clearApiKey"
                  :state="config.rerank.apiKey"
                />
              </div>
            </div>
            <div class="test-row">
              <el-button size="small" plain :loading="testStates.rerank.loading" @click="runTest('rerank')">
                测试重排模型
              </el-button>
              <span
                v-if="testStates.rerank.result"
                class="test-result"
                :class="testStates.rerank.result.ok ? 'is-ok' : 'is-fail'"
              >
                {{ testStates.rerank.result.ok ? '连接成功' : '连接失败' }} ·
                {{ testStates.rerank.result.latencyMs }} ms · {{ testStates.rerank.result.message }}
              </span>
            </div>
          </div>

          <div class="action-bar">
            <div class="test-row">
              <el-button size="small" plain :loading="testStates.chat.loading" @click="runTest('chat')">
                测试对话模型
              </el-button>
              <span
                v-if="testStates.chat.result"
                class="test-result"
                :class="testStates.chat.result.ok ? 'is-ok' : 'is-fail'"
              >
                {{ testStates.chat.result.ok ? '连接成功' : '连接失败' }} ·
                {{ testStates.chat.result.latencyMs }} ms · {{ testStates.chat.result.message }}
              </span>
            </div>
            <el-button type="primary" :loading="savingModel" @click="saveModel">保存模型配置</el-button>
          </div>
          <p class="footnote">连通性测试针对「当前已保存的配置」，修改参数后请先保存再测试；测试不会消耗额外配额以外的资源。</p>
        </el-tab-pane>

        <el-tab-pane label="检索与问答策略" name="strategy">
          <div class="card section-card">
            <div class="section-head">
              <div>
                <h2>
                  拒答闸门（Relevance Guard）
                  <span v-if="config.guard.overridden" class="pill">已自定义</span>
                </h2>
                <p class="hint">政策咨询类问题在未调用工具且检索相关度低于阈值时直接拒答，避免无依据编造；阈值越低越宽松。</p>
              </div>
              <div class="switch-wrap">
                <el-switch v-model="strategyForm.guard.enabled" />
                <span class="muted">{{ strategyForm.guard.enabled ? '已启用' : '已关闭' }}</span>
              </div>
            </div>
            <div class="form-grid three">
              <div class="field">
                <label class="field-label">重排分数下限（0 ~ 1）</label>
                <el-input-number
                  v-model="strategyForm.guard.minRerankScore"
                  :min="0"
                  :max="1"
                  :step="0.01"
                  :precision="2"
                  controls-position="right"
                  style="width: 100%"
                />
                <span class="field-hint">重排可用时生效，默认 0.05</span>
              </div>
              <div class="field">
                <label class="field-label">向量相似度下限（0 ~ 1）</label>
                <el-input-number
                  v-model="strategyForm.guard.minVectorScore"
                  :min="0"
                  :max="1"
                  :step="0.01"
                  :precision="2"
                  controls-position="right"
                  style="width: 100%"
                />
                <span class="field-hint">无重排结果时生效，默认 0.35</span>
              </div>
              <div class="field">
                <label class="field-label">BM25 分数下限</label>
                <el-input-number
                  v-model="strategyForm.guard.minBm25Score"
                  :min="0"
                  :max="1000"
                  :step="0.5"
                  :precision="1"
                  controls-position="right"
                  style="width: 100%"
                />
                <span class="field-hint">无重排结果时兜底，默认 3.0</span>
              </div>
            </div>
          </div>

          <div class="card section-card">
            <div class="section-head">
              <div>
                <h2>
                  混合检索参数
                  <span v-if="config.retrieval.overridden" class="pill">已自定义</span>
                </h2>
                <p class="hint">向量 TopN + BM25 TopN 经 RRF 融合后送入重排；参数越大召回越全，但检索耗时与 Token 消耗越高。</p>
              </div>
            </div>
            <div class="form-grid">
              <div class="field">
                <label class="field-label">单路召回条数（1 ~ 100）</label>
                <el-input-number
                  v-model="strategyForm.retrieval.recallSize"
                  :min="1"
                  :max="100"
                  controls-position="right"
                  style="width: 100%"
                />
                <span class="field-hint">向量与 BM25 各自召回条数，默认 20</span>
              </div>
              <div class="field">
                <label class="field-label">重排候选数（1 ~ 200）</label>
                <el-input-number
                  v-model="strategyForm.retrieval.rerankCandidates"
                  :min="1"
                  :max="200"
                  controls-position="right"
                  style="width: 100%"
                />
                <span class="field-hint">融合后进入重排的最大候选数，默认 20</span>
              </div>
              <div class="field">
                <label class="field-label">默认返回条数（1 ~ 50）</label>
                <el-input-number
                  v-model="strategyForm.retrieval.defaultTopK"
                  :min="1"
                  :max="50"
                  controls-position="right"
                  style="width: 100%"
                />
                <span class="field-hint">对话引用条款的默认条数，默认 5</span>
              </div>
              <div class="field">
                <label class="field-label">RRF 平滑常数（1 ~ 1000）</label>
                <el-input-number
                  v-model="strategyForm.retrieval.rrfK"
                  :min="1"
                  :max="1000"
                  controls-position="right"
                  style="width: 100%"
                />
                <span class="field-hint">score = Σ 1/(k + rank)，默认 60</span>
              </div>
            </div>
          </div>

          <div class="action-bar">
            <span class="muted">修改后点击保存，下一次问答与检索立即按新参数执行。</span>
            <el-button type="primary" :loading="savingStrategy" @click="saveStrategy">保存策略配置</el-button>
          </div>
        </el-tab-pane>

        <el-tab-pane label="提示词" name="prompts">
          <div class="prompt-layout">
            <div class="prompt-list">
              <button
                v-for="prompt in config.prompts"
                :key="prompt.key"
                type="button"
                class="prompt-card"
                :class="{ 'is-on': prompt.key === selectedPromptKey }"
                @click="selectPrompt(prompt.key)"
              >
                <span class="prompt-name">
                  {{ prompt.name }}
                  <span v-if="prompt.customized" class="pill pill--accent">自定义</span>
                </span>
                <span class="muted">{{ prompt.scene }}</span>
              </button>
            </div>
            <div v-if="selectedPrompt" class="card prompt-editor-card">
              <div class="section-head">
                <div>
                  <h2>
                    {{ selectedPrompt.name }}
                    <span v-if="selectedPrompt.customized" class="pill pill--accent">已自定义</span>
                    <span v-else class="pill">内置默认</span>
                  </h2>
                  <p class="hint">{{ selectedPrompt.description }}</p>
                </div>
              </div>
              <div v-if="selectedPrompt.placeholders.length" class="placeholder-row">
                <span class="muted">必需占位符：</span>
                <code v-for="item in selectedPrompt.placeholders" :key="item" class="placeholder-chip">{{ item }}</code>
              </div>
              <el-input
                v-model="promptDraft"
                type="textarea"
                :rows="16"
                resize="vertical"
                class="prompt-textarea"
                placeholder="请输入提示词"
              />
              <div class="prompt-foot">
                <div class="prompt-status">
                  <span class="muted">字数 {{ promptDraft.length }} / 8000</span>
                  <span v-if="promptDirty" class="pill pill--accent">有未保存修改</span>
                  <span v-if="selectedPrompt.customized && selectedPrompt.updatedAt" class="muted">
                    最近修改：{{ selectedPrompt.updatedAt }}{{ selectedPrompt.updatedByName ? ' · ' + selectedPrompt.updatedByName : '' }}
                  </span>
                </div>
                <div class="prompt-actions">
                  <el-button size="small" @click="showDefaultPrompt">查看默认</el-button>
                  <el-button size="small" :disabled="!selectedPrompt.customized" :loading="savingPrompt" @click="restorePrompt">
                    恢复默认
                  </el-button>
                  <el-button type="primary" size="small" :disabled="!canSavePrompt" :loading="savingPrompt" @click="savePrompt">
                    保存提示词
                  </el-button>
                </div>
              </div>
            </div>
          </div>
          <p class="footnote">提示词保存后下一条对话立即生效；请保留全部必需占位符，系统会在运行时填入检索结果、用户问题等变量。</p>
        </el-tab-pane>
      </el-tabs>
    </template>

    <el-dialog v-model="defaultDialog.visible" :title="`内置默认提示词 · ${defaultDialog.name}`" width="720px" append-to-body>
      <pre class="default-prompt">{{ defaultDialog.text }}</pre>
      <template #footer>
        <el-button type="primary" @click="defaultDialog.visible = false">关闭</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.agent-page {
  min-height: 320px;
}

.head-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.summary-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 16px;
}

.summary-card {
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.summary-card .label {
  font-size: 12.5px;
  color: var(--text-2);
  font-weight: 600;
}

.summary-card strong {
  font-size: 20px;
  font-weight: 700;
  letter-spacing: -0.01em;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.muted {
  color: var(--text-3);
  font-size: 12px;
}

.notice {
  border-radius: var(--r-card);
  margin-bottom: 16px;
}

.notice :deep(.el-alert__title) {
  line-height: 1.6;
  font-size: 12.5px;
}

.agent-tabs :deep(.el-tabs__header) {
  margin-bottom: 16px;
}

.section-card {
  padding: 18px 20px;
  margin-bottom: 14px;
}

.section-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 14px;
}

.section-head h2 {
  font-size: 16px;
  font-weight: 650;
  letter-spacing: -0.01em;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.hint {
  margin-top: 5px;
  font-size: 12.5px;
  color: var(--text-2);
  line-height: 1.55;
}

.provider-switch {
  flex-wrap: wrap;
}

.provider-card {
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.provider-card.is-active {
  border-color: var(--accent);
  box-shadow: 0 0 0 3px var(--accent-soft);
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px 16px;
}

.form-grid.three {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.field.span-2 {
  grid-column: span 2;
}

.field-label {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--text-2);
}

.field-hint {
  font-size: 12px;
  color: var(--text-3);
}

.switch-wrap {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
  padding-top: 2px;
}

.test-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 14px;
}

.section-card > .test-row:first-of-type {
  margin-top: 14px;
}

.test-result {
  font-size: 12.5px;
  line-height: 1.5;
  padding: 4px 10px;
  border-radius: 8px;
  word-break: break-word;
}

.test-result.is-ok {
  background: var(--ok-soft);
  color: var(--ok);
}

.test-result.is-fail {
  background: var(--warn-soft);
  color: var(--warn);
}

.action-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
  margin-top: 4px;
}

.action-bar .test-row {
  margin-top: 0;
}

.footnote {
  margin-top: 10px;
  font-size: 12px;
  color: var(--text-3);
}

.prompt-layout {
  display: grid;
  grid-template-columns: 240px minmax(0, 1fr);
  gap: 14px;
  align-items: start;
}

.prompt-list {
  display: grid;
  gap: 8px;
}

.prompt-card {
  text-align: left;
  border: 1px solid var(--sep);
  border-radius: 12px;
  padding: 12px 14px;
  background: var(--surface);
  cursor: pointer;
  display: grid;
  gap: 4px;
  font: inherit;
  color: var(--text);
  transition: all 0.15s ease;
}

.prompt-card:hover {
  border-color: var(--accent);
}

.prompt-card.is-on {
  border-color: var(--accent);
  background: var(--accent-soft);
}

.prompt-name {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  font-size: 13.5px;
  font-weight: 600;
}

.prompt-editor-card {
  padding: 18px 20px;
}

.placeholder-row {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}

.placeholder-chip {
  font-family: var(--mono);
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--surface-sunken);
  color: var(--text);
}

.prompt-textarea :deep(.el-textarea__inner) {
  font-family: var(--mono);
  font-size: 13px;
  line-height: 1.65;
}

.prompt-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: 12px;
}

.prompt-status {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.prompt-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.default-prompt {
  margin: 0;
  max-height: 60vh;
  overflow: auto;
  padding: 14px 16px;
  border-radius: 12px;
  background: var(--surface-sunken);
  font-family: var(--mono);
  font-size: 12.5px;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
}

@media (max-width: 1000px) {
  .summary-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .form-grid.three {
    grid-template-columns: 1fr;
  }

  .prompt-layout {
    grid-template-columns: 1fr;
  }

  .prompt-list {
    grid-template-columns: repeat(auto-fill, minmax(180px, 1fr));
  }
}

@media (max-width: 640px) {
  .summary-grid {
    grid-template-columns: 1fr;
  }

  .form-grid {
    grid-template-columns: 1fr;
  }

  .field.span-2 {
    grid-column: span 1;
  }
}
</style>
