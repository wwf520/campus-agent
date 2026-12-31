<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  fetchCategories,
  fetchItems,
  type BizCategory,
  type BizItemRow
} from '@/api/biz'

const router = useRouter()
const categories = ref<BizCategory[]>([])
const items = ref<BizItemRow[]>([])
const total = ref(0)
const loading = ref(false)
const filters = reactive({
  categoryId: null as number | null,
  keyword: '',
  page: 1,
  size: 9
})

async function loadCategories() {
  const response = await fetchCategories()
  categories.value = response.data.data
}

async function loadItems() {
  loading.value = true
  try {
    const response = await fetchItems({
      page: filters.page,
      size: filters.size,
      keyword: filters.keyword.trim() || undefined,
      categoryId: filters.categoryId ?? undefined,
      status: 1
    })
    items.value = response.data.data.records
    total.value = response.data.data.total
  } finally {
    loading.value = false
  }
}

function selectCategory(id: number | null) {
  filters.categoryId = id
  filters.page = 1
  loadItems()
}

function search() {
  filters.page = 1
  loadItems()
}

function openItem(item: BizItemRow) {
  router.push({ path: '/process-detail', query: { id: String(item.id) } })
}

function categoryName(categoryId: number) {
  return categories.value.find((category) => category.id === categoryId)?.categoryName || '未分类'
}

onMounted(async () => {
  await loadCategories()
  await loadItems()
})
</script>

<template>
  <section>
<div class="hall-toolbar card">
      <div class="category-chips">
        <button class="cat-chip" :class="{ 'is-on': filters.categoryId === null }" @click="selectCategory(null)">
          全部
        </button>
        <button
          v-for="category in categories"
          :key="category.id"
          class="cat-chip"
          :class="{ 'is-on': filters.categoryId === category.id }"
          @click="selectCategory(category.id)"
        >
          {{ category.categoryName }}
        </button>
      </div>
      <div class="hall-search">
        <input
          v-model="filters.keyword"
          placeholder="搜索事项，如：助学金、请假"
          @keydown.enter="search"
        />
        <button class="search-btn" @click="search">搜索</button>
      </div>
    </div>

    <div v-loading="loading" class="item-grid">
      <article v-for="item in items" :key="item.id" class="card item-card" @click="openItem(item)">
        <div class="item-top">
          <span class="pill pill--accent">{{ categoryName(item.categoryId) }}</span>
          <span v-if="item.onlineAvailable" class="pill pill--ok">可在线办理</span>
          <span v-else class="pill">线下办理</span>
        </div>
        <h2>{{ item.itemName }}</h2>
        <p class="item-summary">{{ item.summary || '暂无事项简介' }}</p>
        <div class="item-meta">
          <span v-if="item.timeLimit">办理时限：{{ item.timeLimit }}</span>
          <span v-if="item.expectedDays">预计 {{ item.expectedDays }} 天办结</span>
        </div>
        <div class="item-foot">查看办理指引 →</div>
      </article>
      <el-empty v-if="!loading && !items.length" description="没有匹配的事项，试试其他关键词" />
    </div>

    <el-pagination
      v-if="total > filters.size"
      v-model:current-page="filters.page"
      :page-size="filters.size"
      :total="total"
      layout="prev, pager, next"
      class="hall-pagination"
      @current-change="loadItems"
    />
  </section>
</template>

<style scoped>
.hall-toolbar {
  margin-top: 18px;
  padding: 14px 16px;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.category-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.cat-chip {
  border: 1px solid var(--sep-strong);
  background: var(--surface);
  color: var(--text-2);
  border-radius: 999px;
  padding: 6px 14px;
  font-size: 12.5px;
  cursor: pointer;
}

.cat-chip:hover {
  border-color: var(--accent);
  color: var(--accent);
}

.cat-chip.is-on {
  background: var(--accent);
  border-color: var(--accent);
  color: #fff;
}

.hall-search {
  display: flex;
  gap: 8px;
}

.hall-search input {
  width: 240px;
  border: 1px solid var(--sep-strong);
  border-radius: 10px;
  background: var(--surface);
  color: var(--text);
  padding: 8px 12px;
  font-size: 13px;
}

.hall-search input:focus {
  outline: none;
  border-color: var(--accent);
}

.search-btn {
  border: 0;
  border-radius: 10px;
  background: var(--accent);
  color: #fff;
  font-size: 13px;
  font-weight: 600;
  padding: 8px 16px;
  cursor: pointer;
}

.item-grid {
  margin-top: 16px;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
  gap: 14px;
  min-height: 160px;
}

.item-card {
  padding: 18px 20px;
  cursor: pointer;
  transition: transform 0.15s, box-shadow 0.15s;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.item-card:hover {
  transform: translateY(-2px);
  box-shadow: var(--shadow-1), 0 10px 24px rgba(0, 0, 0, 0.08);
}

.item-top {
  display: flex;
  gap: 8px;
}

.item-card h2 {
  font-size: 16.5px;
  font-weight: 650;
}

.item-summary {
  font-size: 12.5px;
  color: var(--text-2);
  line-height: 1.55;
  min-height: 38px;
}

.item-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  font-size: 11.5px;
  color: var(--text-3);
}

.item-foot {
  margin-top: auto;
  font-size: 12px;
  color: var(--accent);
  font-weight: 600;
}

.hall-pagination {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
