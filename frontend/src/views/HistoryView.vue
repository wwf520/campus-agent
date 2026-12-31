<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { deleteSession, listMessages, listSessions, type ChatMessageRow, type ChatSessionRow } from '@/api/chat'
import { renderRichText } from '@/utils/richText'

const router = useRouter()
const sessions = ref<ChatSessionRow[]>([])
const activeId = ref<number | null>(null)
const messages = ref<ChatMessageRow[]>([])
const loading = ref(false)
const keyword = ref('')
const filteredSessions = computed(() => {
  const k = keyword.value.trim()
  return k ? sessions.value.filter((s) => s.title.includes(k)) : sessions.value
})

async function load() {
  loading.value = true
  try {
    const response = await listSessions()
    sessions.value = response.data.data
    if (sessions.value.length) {
      await selectSession(sessions.value[0].id)
    }
  } finally {
    loading.value = false
  }
}

async function selectSession(id: number) {
  activeId.value = id
  const response = await listMessages(id)
  messages.value = response.data.data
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
  if (activeId.value === session.id) {
    activeId.value = null
    messages.value = []
    if (sessions.value.length) {
      await selectSession(sessions.value[0].id)
    }
  }
}

function fmt(value?: string | null) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

function continueChat() {
  if (activeId.value) {
    router.push({ path: '/chat', query: { session: String(activeId.value) } })
  }
}

onMounted(load)
</script>

<template>
  <section>
<div class="history-layout">
      <div v-loading="loading" class="card session-pane">
        <el-input v-model="keyword" placeholder="搜索会话标题" clearable size="small" />
        <div
          v-for="session in filteredSessions"
          :key="session.id"
          class="session-card"
          :class="{ 'is-on': activeId === session.id }"
          @click="selectSession(session.id)"
        >
          <div class="sc-body">
            <strong>{{ session.title }}</strong>
            <span class="meta">{{ session.messageCount }} 条消息 · {{ fmt(session.lastActiveAt) }}</span>
          </div>
          <button class="sc-del" title="删除会话" @click.stop="removeSession(session)">删除</button>
        </div>
        <p v-if="!filteredSessions.length && !loading" class="empty-text">
          {{ sessions.length ? '没有匹配的会话' : '还没有会话，去智能咨询开始第一问' }}
        </p>
      </div>

      <div class="card message-pane">
        <template v-if="activeId">
          <div class="pane-head">
            <strong>{{ sessions.find((s) => s.id === activeId)?.title || '会话' }}</strong>
            <el-button type="primary" plain size="small" @click="continueChat">继续对话</el-button>
          </div>
          <div class="message-list">
            <div
              v-for="message in messages"
              :key="message.id"
              class="message"
              :class="message.role === 'user' ? 'is-user' : 'is-assistant'"
            >
              <span class="role">{{ message.role === 'user' ? '我' : '智办助手' }}</span>
              <p v-if="message.role === 'assistant'" class="content" v-html="renderRichText(message.content)"></p>
              <p v-else class="content">{{ message.content }}</p>
              <span v-if="message.referencesJson" class="pill pill--accent">含条款引用</span>
            </div>
          </div>
        </template>
        <p v-else class="empty-text">从左侧选择一条会话查看内容</p>
      </div>
    </div>
  </section>
</template>

<style scoped>
.history-layout {
  display: grid;
  grid-template-columns: 320px 1fr;
  gap: 14px;
  align-items: start;
}

.session-pane {
  padding: 14px;
  display: grid;
  gap: 8px;
  max-height: 620px;
  overflow: auto;
}

.session-card {
  position: relative;
  text-align: left;
  border: 1px solid var(--sep);
  border-radius: 12px;
  padding: 10px 14px;
  background: var(--surface);
  cursor: pointer;
  display: grid;
  gap: 3px;
  transition: all 0.15s ease;
}

.session-card:hover {
  border-color: var(--accent);
}

.session-card.is-on {
  border-color: var(--accent);
  background: var(--accent-soft);
}

.sc-body {
  display: grid;
  gap: 3px;
  min-width: 0;
}

.sc-del {
  position: absolute;
  right: 8px;
  top: 8px;
  border: 1px solid transparent;
  background: transparent;
  color: var(--text-3);
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 8px;
  cursor: pointer;
  opacity: 0;
  transition: all 0.15s ease;
}

.session-card:hover .sc-del {
  opacity: 1;
}

.sc-del:hover {
  color: #d70015;
  border-color: rgba(215, 0, 21, 0.3);
  background: rgba(215, 0, 21, 0.06);
}

.session-card strong {
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.meta {
  font-size: 11.5px;
  color: var(--text-3);
}

.message-pane {
  padding: 18px 22px;
  min-height: 420px;
}

.pane-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
}

.message-list {
  display: grid;
  gap: 14px;
}

.message {
  display: grid;
  gap: 4px;
  max-width: 92%;
}

.message.is-user {
  justify-self: end;
  text-align: right;
}

.role {
  font-size: 11.5px;
  color: var(--text-3);
}

.content {
  margin: 0;
  font-size: 13px;
  line-height: 1.65;
  padding: 10px 14px;
  border-radius: 14px;
  background: var(--surface-sunken);
  white-space: pre-wrap;
  text-align: left;
}

:deep(mark) {
  background: rgba(255, 159, 10, 0.28);
  color: inherit;
  border-radius: 4px;
  padding: 0 2px;
  font-weight: 600;
}

.is-user .content {
  background: var(--accent-soft);
}

.empty-text {
  color: var(--text-3);
  font-size: 13px;
  text-align: center;
  margin: 24px 0;
}

@media (max-width: 900px) {
  .history-layout {
    grid-template-columns: 1fr;
  }
}
</style>
