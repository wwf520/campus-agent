<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  fetchBrowseChunks,
  fetchBrowseDocuments,
  type BrowseChunk,
  type BrowseDetail,
  type BrowseDocument
} from '@/api/kb'

const route = useRoute()
const documents = ref<BrowseDocument[]>([])
const docTotal = ref(0)
const keyword = ref('')
const page = ref(1)
const size = 20
const loadingDocs = ref(false)
const loadingDetail = ref(false)
const selectedId = ref<number | null>(null)
const detail = ref<BrowseDetail | null>(null)
const highlightChunkId = computed(() => Number(route.query.chunkId) || 0)

async function loadDocuments() {
  loadingDocs.value = true
  try {
    const response = await fetchBrowseDocuments({
      page: page.value,
      size,
      keyword: keyword.value || undefined
    })
    documents.value = response.data.data.records
    docTotal.value = response.data.data.total
    const target = Number(route.query.docId)
    if (target && documents.value.some((doc) => doc.id === target)) {
      await selectDocument(target)
    } else if (!selectedId.value && documents.value.length) {
      await selectDocument(documents.value[0].id)
    }
  } finally {
    loadingDocs.value = false
  }
}

async function selectDocument(documentId: number) {
  selectedId.value = documentId
  loadingDetail.value = true
  try {
    const response = await fetchBrowseChunks(documentId)
    detail.value = response.data.data
    await nextTick()
    if (highlightChunkId.value) {
      document.getElementById(`clause-${highlightChunkId.value}`)?.scrollIntoView({
        behavior: 'smooth',
        block: 'center'
      })
    }
  } catch {
    detail.value = null
  } finally {
    loadingDetail.value = false
  }
}

function search() {
  page.value = 1
  loadDocuments()
}

function chunkAnchor(chunk: BrowseChunk) {
  return `clause-${chunk.id}`
}

onMounted(loadDocuments)
</script>

<template>
  <section>
<div class="kb-layout">
      <div class="card doc-pane">
        <el-input
          v-model="keyword"
          placeholder="搜索文件名或文号"
          clearable
          @keyup.enter="search"
          @clear="search"
        />
        <div v-loading="loadingDocs" class="doc-list">
          <button
            v-for="doc in documents"
            :key="doc.id"
            type="button"
            class="doc-card"
            :class="{ 'is-on': selectedId === doc.id }"
            @click="selectDocument(doc.id)"
          >
            <strong>{{ doc.title }}</strong>
            <span class="doc-meta">{{ doc.docNo || '—' }}</span>
            <span class="doc-meta">{{ doc.chunkCount || 0 }} 条条款 · {{ doc.academicYear || '—' }}</span>
          </button>
          <p v-if="!documents.length && !loadingDocs" class="empty-text">暂无生效文件</p>
        </div>
        <div v-if="docTotal > size" class="pager">
          <el-button size="small" :disabled="page === 1" @click="page--; loadDocuments()">上一页</el-button>
          <span class="muted">{{ page }} / {{ Math.ceil(docTotal / size) }}</span>
          <el-button size="small" :disabled="page >= Math.ceil(docTotal / size)" @click="page++; loadDocuments()">下一页</el-button>
        </div>
      </div>

      <div v-loading="loadingDetail" class="card detail-pane">
        <template v-if="detail">
          <div class="doc-head">
            <h2>{{ detail.document.title }}</h2>
            <div class="doc-pills">
              <span class="pill">{{ detail.document.docNo || '无文号' }}</span>
              <span v-if="detail.document.effectiveDate" class="pill">生效 {{ detail.document.effectiveDate }}</span>
              <span v-if="detail.document.applicableObject" class="pill pill--accent">{{ detail.document.applicableObject }}</span>
            </div>
          </div>

          <article
            v-for="chunk in detail.chunks"
            :id="chunkAnchor(chunk)"
            :key="chunk.id"
            class="chunk"
            :class="{ 'is-highlight': highlightChunkId === chunk.id }"
          >
            <div class="chunk-head">
              <span class="clause-no">{{ chunk.clauseNo || '条款' }}</span>
              <span v-if="chunk.title" class="chunk-title">{{ chunk.title }}</span>
              <span v-if="chunk.chapter" class="pill">{{ chunk.chapter }}</span>
            </div>
            <p class="chunk-content">{{ chunk.content }}</p>
            <p v-if="chunk.applicableObject" class="chunk-meta">适用对象：{{ chunk.applicableObject }}</p>
          </article>
          <p v-if="!detail.chunks.length" class="empty-text">该文件暂无有效条款</p>
        </template>
        <p v-else class="empty-text">从左侧选择一份政策文件</p>
      </div>
    </div>
  </section>
</template>

<style scoped>
.kb-layout {
  display: grid;
  grid-template-columns: 320px 1fr;
  gap: 14px;
  align-items: start;
}

.doc-pane {
  padding: 14px;
  display: grid;
  gap: 12px;
  position: sticky;
  top: 14px;
}

.doc-list {
  display: grid;
  gap: 8px;
  min-height: 120px;
}

.doc-card {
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

.doc-card:hover {
  border-color: var(--accent);
}

.doc-card.is-on {
  border-color: var(--accent);
  background: var(--accent-soft);
}

.doc-card strong {
  font-size: 13.5px;
  line-height: 1.4;
}

.doc-meta {
  font-size: 11.5px;
  color: var(--text-3);
}

.detail-pane {
  padding: 22px 26px;
  min-height: 480px;
}

.doc-head h2 {
  margin: 0 0 10px;
  font-size: 20px;
  font-weight: 680;
}

.doc-pills {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 18px;
}

.chunk {
  border-top: 1px solid var(--sep);
  padding: 16px 4px;
  border-radius: 10px;
  transition: background 0.3s ease;
}

.chunk.is-highlight {
  background: rgba(255, 214, 10, 0.18);
  box-shadow: 0 0 0 2px rgba(255, 159, 10, 0.35);
}

.chunk-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}

.clause-no {
  font-family: var(--mono);
  font-weight: 700;
  font-size: 13px;
  color: var(--accent);
}

.chunk-title {
  font-size: 13.5px;
  font-weight: 600;
}

.chunk-content {
  margin: 0;
  font-size: 13.5px;
  line-height: 1.75;
  color: var(--text);
  white-space: pre-wrap;
}

.chunk-meta {
  margin: 8px 0 0;
  font-size: 11.5px;
  color: var(--text-3);
}

.empty-text {
  color: var(--text-3);
  font-size: 13px;
  text-align: center;
  margin: 24px 0;
}

.muted {
  color: var(--text-3);
  font-size: 12px;
}

.pager {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 10px;
}

@media (max-width: 900px) {
  .kb-layout {
    grid-template-columns: 1fr;
  }

  .doc-pane {
    position: static;
  }
}
</style>
