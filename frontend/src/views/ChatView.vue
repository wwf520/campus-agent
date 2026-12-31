<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createSession,
  fetchClause,
  listMessages,
  listSessions,
  issueSseTicketApi,
  streamUrl,
  submitFeedback,
  deleteSession,
  type ChatMessageRow,
  type ChatSessionRow,
  type ClauseDetail
} from '@/api/chat'
import { useRoute, useRouter } from 'vue-router'
import { renderRichText } from '@/utils/richText'

const route = useRoute()
const router = useRouter()
const sessions = ref<ChatSessionRow[]>([])
const RECENT_SESSION_LIMIT = 8
const visibleSessions = ref<ChatSessionRow[]>([])
const activeId = ref<number | null>(null)
const messages = ref<ChatMessageRow[]>([])
const draft = ref('')
const sending = ref(false)
const streamText = ref('')
const scrollBox = ref<HTMLElement>()
let source: EventSource | null = null

interface ApplyLinkInfo {
  itemId: number
  itemName: string
  itemCode?: string
  path: string
  materialsPath?: string
  formDraft?: {
    fieldCount?: number
    missingCount?: number
    missingFields?: string[]
    ready?: boolean
    sessionId?: number
  }
}

const applyLink = ref<ApplyLinkInfo | null>(null)

function applyLinkOf(message: ChatMessageRow): ApplyLinkInfo | null {
  if (!message.retrievalInfo) {
    return null
  }
  try {
    const info = JSON.parse(message.retrievalInfo)
    return info?.applyLink || null
  } catch {
    return null
  }
}

function needFieldsOf(message: ChatMessageRow): string[] {
  const draft = applyLinkOf(message)?.formDraft
  if (!draft || draft.ready) {
    return []
  }
  return draft.missingFields || []
}

const streamNeedFields = computed(() => {
  const draft = applyLink.value?.formDraft
  if (!draft || draft.ready) {
    return []
  }
  return draft.missingFields || []
})

const clause = reactive<{ open: boolean; loading: boolean; data: ClauseDetail | null }>({
  open: false,
  loading: false,
  data: null
})
const expandedTrace = ref<number[]>([])
const feedbackMap = reactive<Record<number, 'up' | 'down'>>({})

function syncVisibleSessions() {
  visibleSessions.value = sessions.value.slice(0, RECENT_SESSION_LIMIT)
}

async function loadSessions() {
  const response = await listSessions()
  sessions.value = response.data.data
  syncVisibleSessions()
  const target = Number(route.query.session)
  if (target && sessions.value.some((session) => session.id === target)) {
    await selectSession(target)
  } else if (activeId.value === null && sessions.value.length) {
    await selectSession(sessions.value[0].id)
  }
  const prefill = route.query.q
  if (typeof prefill === 'string' && prefill) {
    draft.value = prefill
  }
}

async function refreshSessionList() {
  const response = await listSessions()
  sessions.value = response.data.data
  syncVisibleSessions()
}

async function selectSession(id: number) {
  activeId.value = id
  applyLink.value = null
  const response = await listMessages(id)
  messages.value = response.data.data
  expandedTrace.value = []
  scrollToBottom()
}

async function removeSession(session: ChatSessionRow) {
  await ElMessageBox.confirm(`确定删除会话「${session.title}」吗？聊天记录将一并清除。`, '删除会话', {
    type: 'warning',
    confirmButtonText: '删除',
    cancelButtonText: '取消'
  })
  await deleteSession(session.id)
  ElMessage.success('会话已删除')
  sessions.value = sessions.value.filter((item) => item.id !== session.id)
  syncVisibleSessions()
  if (activeId.value === session.id) {
    closeSource()
    streamText.value = ''
    sending.value = false
    activeId.value = null
    messages.value = []
    if (sessions.value.length) {
      await selectSession(sessions.value[0].id)
    }
  }
}

async function newSession() {
  const response = await createSession()
  sessions.value = [response.data.data, ...sessions.value]
  syncVisibleSessions()
  activeId.value = response.data.data.id
  messages.value = []
  scrollToBottom()
}

function scrollToBottom() {
  nextTick(() => {
    const box = scrollBox.value
    if (box) {
      box.scrollTop = box.scrollHeight
    }
  })
}

function closeSource() {
  source?.close()
  source = null
}

async function finishAndReload() {
  closeSource()
  sending.value = false
  streamText.value = ''
  if (activeId.value !== null) {
    const response = await listMessages(activeId.value)
    messages.value = response.data.data
  }
  await refreshSessionList()
  scrollToBottom()
}

async function send() {
  const question = draft.value.trim()
  if (!question || sending.value) {
    return
  }
  if (activeId.value === null) {
    await newSession()
  }
  draft.value = ''
  sending.value = true
  streamText.value = ''
  applyLink.value = null
  let ticket = ''
  try {
    const ticketResponse = await issueSseTicketApi()
    ticket = ticketResponse.data.data.ticket
  } catch {
    draft.value = question
    sending.value = false
    return
  }
  messages.value.push({
    id: -Date.now(),
    sessionId: activeId.value as number,
    role: 'user',
    content: question
  })
  scrollToBottom()

  const url = streamUrl(activeId.value as number, question, ticket)
  source = new EventSource(url)
  let answer = ''

  source.addEventListener('chunk', (event: MessageEvent) => {
    const data = JSON.parse(event.data)
    answer += data.delta
    streamText.value = answer
    scrollToBottom()
  })
  source.addEventListener('apply_link', (event: MessageEvent) => {
    try {
      applyLink.value = JSON.parse(event.data)
      scrollToBottom()
    } catch {
      // 事件格式异常时忽略
    }
  })
  source.addEventListener('done', () => {
    applyLink.value = null
    finishAndReload()
  })
  source.addEventListener('error', (event: MessageEvent) => {
    if (event.data) {
      try {
        const data = JSON.parse(event.data)
        ElMessage.error(data.message || '生成失败，请重试')
      } catch {
        ElMessage.error('生成失败，请重试')
      }
      finishAndReload()
    } else if (sending.value) {
      ElMessage.error('SSE 连接中断，请重试')
      closeSource()
      sending.value = false
    }
  })
}

interface Reference {
  chunkId?: number
  clauseNo?: string
  docTitle?: string
  title?: string
}

function referencesOf(message: ChatMessageRow): Reference[] {
  if (!message.referencesJson) {
    return []
  }
  try {
    return JSON.parse(message.referencesJson)
  } catch {
    return []
  }
}

interface TraceInfo {
  rewrittenQuery?: string
  vectorHitCount?: number
  bm25HitCount?: number
  rerankApplied?: boolean
  tools?: Array<{ tool: string; success: boolean; code: string; message?: string }>
  guard?: { refuse?: boolean; reason?: string }
  citationCheck?: { valid?: string[]; invalid?: string[] }
}

function traceOf(message: ChatMessageRow): TraceInfo | null {
  if (!message.retrievalInfo) {
    return null
  }
  try {
    return JSON.parse(message.retrievalInfo)
  } catch {
    return null
  }
}

function intentOf(message: ChatMessageRow): string | null {
  const index = messages.value.findIndex((item) => item.id === message.id)
  for (let i = index - 1; i >= 0; i--) {
    if (messages.value[i].role === 'user') {
      return messages.value[i].intent || null
    }
  }
  return null
}

function toggleTrace(messageId: number) {
  const position = expandedTrace.value.indexOf(messageId)
  if (position >= 0) {
    expandedTrace.value.splice(position, 1)
  } else {
    expandedTrace.value.push(messageId)
  }
}

function traceOpen(messageId: number) {
  return expandedTrace.value.includes(messageId)
}

async function openClause(chunkId?: number) {
  if (!chunkId) {
    return
  }
  clause.open = true
  clause.loading = true
  clause.data = null
  try {
    const response = await fetchClause(chunkId)
    clause.data = response.data.data
  } finally {
    clause.loading = false
  }
}

async function handleFeedback(message: ChatMessageRow, rating: 0 | 1) {
  if (message.id <= 0) {
    return
  }
  await submitFeedback(message.id, rating)
  feedbackMap[message.id] = rating === 1 ? 'up' : 'down'
  ElMessage.success(rating === 1 ? '感谢反馈：回答有帮助' : '已记录反馈，我们会继续改进')
}

onMounted(loadSessions)
onBeforeUnmount(closeSource)
</script>

<template>
  <section class="chat-page">
<div class="chat-shell card">
      <aside class="session-pane">
        <button class="new-chat" @click="newSession">＋ 新会话</button>
        <div class="session-list">
          <div
            v-for="session in visibleSessions"
            :key="session.id"
            class="session-item"
            :class="{ 'is-on': session.id === activeId }"
            @click="selectSession(session.id)"
          >
            <span class="session-title">{{ session.title }}</span>
            <span class="session-meta">{{ session.messageCount }} 条 · {{ session.lastActiveAt || '' }}</span>
            <button class="session-del" title="删除会话" @click.stop="removeSession(session)">×</button>
          </div>
          <p v-if="!sessions.length" class="session-empty">还没有会话，点上方按钮开始。</p>
          <button v-else-if="sessions.length > visibleSessions.length" class="session-more" @click="router.push('/history')">
            查看全部 {{ sessions.length }} 个会话 →
          </button>
        </div>
      </aside>

      <main class="dialog-pane">
        <div ref="scrollBox" class="msg-scroll">
          <div v-if="!messages.length && !streamText" class="chat-welcome">
            <h2>你好，我是智办助手</h2>
            <p>可以问我：“国家助学金申请条件是什么？”、“家庭经济困难认定分几档？”</p>
          </div>

          <article
            v-for="message in messages"
            :key="message.id"
            class="msg"
            :class="message.role === 'user' ? 'is-user' : 'is-ai'"
          >
            <div class="bubble">
              <p v-if="message.role === 'assistant'" v-html="renderRichText(message.content)"></p>
              <p v-else>{{ message.content }}</p>

              <div v-if="message.role === 'assistant' && needFieldsOf(message).length" class="need-hint">
                <span>你还需要提供：</span>
                <strong>{{ needFieldsOf(message).join('、') }}</strong>
              </div>

              <div v-if="message.role === 'assistant' && applyLinkOf(message)" class="msg-apply-row">
                <el-button
                  size="small"
                  type="primary"
                  plain
                  @click="router.push(applyLinkOf(message)!.path)"
                >
                  {{ applyLinkOf(message)!.formDraft ? '去填写并确认提交' : '去申请办理' }} · {{ applyLinkOf(message)!.itemName }}
                </el-button>
              </div>

              <div v-if="message.role === 'assistant' && referencesOf(message).length" class="refs">
                <button
                  v-for="(ref, index) in referencesOf(message)"
                  :key="index"
                  class="ref-pill"
                  :title="ref.docTitle || '查看条款原文'"
                  @click="openClause(ref.chunkId)"
                >
                  {{ ref.clauseNo || '前言' }}
                </button>
              </div>

              <div v-if="message.role === 'assistant'" class="msg-tools">
                <span v-if="message.latencyMs" class="msg-meta">{{ message.latencyMs }}ms</span>
                <span v-if="intentOf(message)" class="pill">{{ intentOf(message) }}</span>
                <button class="trace-toggle" @click="toggleTrace(message.id)">
                  {{ traceOpen(message.id) ? '收起轨迹' : '闭环轨迹' }}
                </button>
                <template v-if="message.id > 0">
                  <button
                    class="fb-btn"
                    :class="{ 'is-on': feedbackMap[message.id] === 'up' }"
                    :disabled="feedbackMap[message.id] === 'up'"
                    @click="handleFeedback(message, 1)"
                  >
                    有帮助
                  </button>
                  <button
                    class="fb-btn"
                    :class="{ 'is-on': feedbackMap[message.id] === 'down' }"
                    :disabled="feedbackMap[message.id] === 'down'"
                    @click="handleFeedback(message, 0)"
                  >
                    没帮助
                  </button>
                </template>
              </div>

              <div v-if="message.role === 'assistant' && traceOpen(message.id) && traceOf(message)" class="trace-panel">
                <span v-if="traceOf(message)?.rewrittenQuery" class="pill">改写：{{ traceOf(message)?.rewrittenQuery }}</span>
                <span class="pill">向量 {{ traceOf(message)?.vectorHitCount ?? 0 }} · BM25 {{ traceOf(message)?.bm25HitCount ?? 0 }}</span>
                <span class="pill" :class="{ 'pill--ok': traceOf(message)?.rerankApplied }">
                  {{ traceOf(message)?.rerankApplied ? '已重排' : 'RRF 排序' }}
                </span>
                <span
                  v-for="(tool, index) in traceOf(message)?.tools || []"
                  :key="index"
                  class="pill"
                  :class="{ 'pill--ok': tool.success }"
                >
                  工具 {{ tool.tool }} {{ tool.success ? '成功' : '失败(' + tool.code + ')' }}
                </span>
                <span v-if="traceOf(message)?.guard?.refuse" class="pill">拒答：{{ traceOf(message)?.guard?.reason }}</span>
                <span v-if="traceOf(message)?.citationCheck" class="pill">
                  引用 {{ traceOf(message)?.citationCheck?.valid?.length || 0 }} 有效
                  <template v-if="(traceOf(message)?.citationCheck?.invalid?.length || 0) > 0">
                    / {{ traceOf(message)?.citationCheck?.invalid?.length }} 无效
                  </template>
                </span>
              </div>
            </div>
          </article>

          <article v-if="streamText" class="msg is-ai">
            <div class="bubble">
              <p><span v-html="renderRichText(streamText)"></span><span class="cursor" /></p>
              <div v-if="streamNeedFields.length" class="need-hint">
                <span>你还需要提供：</span>
                <strong>{{ streamNeedFields.join('、') }}</strong>
              </div>
            </div>
          </article>

          <article v-else-if="sending" class="msg is-ai">
            <div class="bubble typing-bubble" aria-label="正在思考">
              <span class="typing-dots" aria-hidden="true"><i></i><i></i><i></i></span>
            </div>
          </article>

        </div>

        <div class="composer">
          <textarea
            v-model="draft"
            rows="2"
            placeholder="描述你的情况，例如：我是计算机学院 2023 级本科生，家庭经济困难，想申请国家助学金"
            @keydown.enter.exact.prevent="send"
          />
          <button class="send-btn" :disabled="sending || !draft.trim()" @click="send">
            {{ sending ? '生成中…' : '发送' }}
          </button>
        </div>
      </main>
    </div>

    <el-drawer v-model="clause.open" title="条款原文" size="440px">
      <div v-if="clause.loading" class="clause-loading">正在加载条款…</div>
      <div v-else-if="clause.data" class="clause-body">
        <div class="clause-doc">{{ clause.data.docTitle }}</div>
        <h3>{{ clause.data.clauseNo || '前言' }} {{ clause.data.title }}</h3>
        <p class="clause-content">{{ clause.data.content }}</p>
        <p class="clause-meta">适用对象：{{ clause.data.applicableObject || '—' }}</p>
        <p class="clause-meta">生效日期：{{ clause.data.effectiveDate || '—' }}</p>
      </div>
    </el-drawer>
  </section>
</template>

<style scoped>
.chat-page {
  display: flex;
  flex-direction: column;
  min-height: 0;
  height: 100%;
}

.chat-shell {
  margin-top: 18px;
  display: grid;
  grid-template-columns: 260px 1fr;
  min-height: 560px;
  height: calc(100vh - 210px);
  overflow: hidden;
}

.session-pane {
  min-height: 0;
  border-right: 1px solid var(--sep);
  display: flex;
  flex-direction: column;
  padding: 14px;
  gap: 10px;
  background: var(--surface-2, rgba(0, 0, 0, 0.015));
}

.new-chat {
  border: 1px solid var(--sep-strong);
  background: var(--surface);
  color: var(--accent);
  border-radius: 10px;
  padding: 9px 12px;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}

.new-chat:hover {
  border-color: var(--accent);
}

.session-list {
  overflow-y: auto;
  display: grid;
  gap: 4px;
  align-content: start;
}

.session-item {
  position: relative;
  text-align: left;
  border: 0;
  background: transparent;
  border-radius: 10px;
  padding: 9px 10px;
  cursor: pointer;
  display: grid;
  gap: 3px;
}

.session-del {
  position: absolute;
  right: 6px;
  top: 6px;
  border: 0;
  background: transparent;
  color: var(--text-3);
  font-size: 14px;
  line-height: 1;
  padding: 2px 5px;
  border-radius: 6px;
  cursor: pointer;
  opacity: 0;
  transition: all 0.15s ease;
}

.session-item:hover .session-del {
  opacity: 1;
}

.session-del:hover {
  color: #d70015;
  background: rgba(215, 0, 21, 0.08);
}

.session-item:hover,
.session-item.is-on {
  background: var(--accent-soft);
}

.session-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.session-meta {
  font-size: 11px;
  color: var(--text-3);
}

.session-empty {
  font-size: 12px;
  color: var(--text-3);
  padding: 6px 4px;
}

.dialog-pane {
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.msg-scroll {
  flex: 1;
  overflow-y: auto;
  padding: 22px 24px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.chat-welcome {
  margin: auto;
  text-align: center;
  color: var(--text-2);
}

.chat-welcome h2 {
  font-size: 18px;
  color: var(--text);
}

.chat-welcome p {
  margin-top: 8px;
  font-size: 13px;
}

.msg {
  display: flex;
}

.msg.is-user {
  justify-content: flex-end;
}

.bubble {
  max-width: 76%;
  border-radius: 14px;
  padding: 10px 14px;
  background: var(--surface-2, rgba(0, 0, 0, 0.035));
  border: 1px solid var(--sep);
  font-size: 13.5px;
  line-height: 1.6;
  white-space: pre-wrap;
}

.bubble :deep(mark) {
  background: rgba(255, 159, 10, 0.28);
  color: inherit;
  border-radius: 4px;
  padding: 0 2px;
  font-weight: 600;
}

.bubble :deep(strong) {
  font-weight: 700;
}

.session-more {
  border: 0;
  background: transparent;
  color: var(--accent);
  font-size: 12px;
  padding: 6px 8px;
  cursor: pointer;
  text-align: left;
}

.session-more:hover {
  text-decoration: underline;
}

.msg.is-user .bubble {
  background: var(--accent);
  border-color: var(--accent);
  color: #fff;
}

.need-hint {
  margin-top: 10px;
  padding: 9px 12px;
  border-radius: 10px;
  border-left: 3px solid var(--warn);
  background: var(--warn-soft);
  color: var(--warn);
  font-size: 13px;
  line-height: 1.6;
  word-break: break-word;
}

.need-hint strong {
  font-weight: 700;
}

.msg-apply-row {
  margin-top: 8px;
}

.refs {
  margin-top: 8px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.ref-pill {
  font-size: 11px;
  border-radius: 999px;
  padding: 2px 8px;
  background: var(--accent-soft);
  color: var(--accent);
  border: 0;
  cursor: pointer;
}

.ref-pill:hover {
  text-decoration: underline;
}

.msg-tools {
  margin-top: 8px;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.msg-meta {
  font-size: 10.5px;
  color: var(--text-3);
}

.trace-toggle,
.fb-btn {
  border: 1px solid var(--sep-strong);
  background: var(--surface);
  color: var(--text-2);
  border-radius: 999px;
  padding: 2px 9px;
  font-size: 11px;
  cursor: pointer;
}

.trace-toggle:hover,
.fb-btn:hover {
  border-color: var(--accent);
  color: var(--accent);
}

.fb-btn.is-on {
  border-color: var(--accent);
  color: var(--accent);
  background: var(--accent-soft);
}

.fb-btn:disabled {
  opacity: 0.7;
  cursor: default;
}

.trace-panel {
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed var(--sep);
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.cursor {
  display: inline-block;
  width: 2px;
  height: 1em;
  margin-left: 2px;
  background: var(--accent);
  vertical-align: -2px;
  animation: blink 1s steps(2, start) infinite;
}

@keyframes blink {
  50% {
    opacity: 0;
  }
}

.typing-bubble {
  display: inline-flex;
  align-items: center;
  padding: 12px 16px;
}

.typing-dots {
  display: inline-flex;
  gap: 5px;
  align-items: center;
  height: 1em;
}

.typing-dots i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--text-3);
  animation: typing-bounce 1.2s infinite ease-in-out;
}

.typing-dots i:nth-child(2) {
  animation-delay: 0.15s;
}

.typing-dots i:nth-child(3) {
  animation-delay: 0.3s;
}

@keyframes typing-bounce {
  0%,
  60%,
  100% {
    transform: translateY(0);
    opacity: 0.4;
  }
  30% {
    transform: translateY(-5px);
    opacity: 1;
  }
}

.composer {
  border-top: 1px solid var(--sep);
  padding: 12px 14px;
  display: flex;
  gap: 10px;
  align-items: flex-end;
}

.composer textarea {
  flex: 1;
  resize: none;
  border-radius: 12px;
  border: 1px solid var(--sep-strong);
  background: var(--surface);
  color: var(--text);
  padding: 10px 12px;
  font-size: 13.5px;
  font-family: inherit;
  line-height: 1.5;
}

.composer textarea:focus {
  outline: none;
  border-color: var(--accent);
}

.send-btn {
  border: 0;
  border-radius: 12px;
  background: var(--accent);
  color: #fff;
  font-size: 13.5px;
  font-weight: 600;
  padding: 10px 18px;
  cursor: pointer;
}

.send-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.clause-loading {
  color: var(--text-2);
  font-size: 13px;
}

.clause-doc {
  font-size: 12px;
  color: var(--text-2);
}

.clause-body h3 {
  margin-top: 10px;
  font-size: 16px;
}

.clause-content {
  margin-top: 10px;
  font-size: 13.5px;
  line-height: 1.7;
}

.clause-meta {
  margin-top: 8px;
  font-size: 12px;
  color: var(--text-2);
}

@media (max-width: 900px) {
  .chat-shell {
    grid-template-columns: 1fr;
    grid-template-rows: auto 1fr;
    height: calc(100vh - 170px);
    min-height: 460px;
  }

  .session-pane {
    border-right: 0;
    border-bottom: 1px solid var(--sep);
    max-height: 150px;
    overflow: hidden;
  }

  .session-list {
    min-height: 0;
  }

  .msg-scroll {
    padding: 16px;
  }
}
</style>
