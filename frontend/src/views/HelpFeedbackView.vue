<script setup lang="ts">
import { useRouter } from 'vue-router'

const router = useRouter()

const FAQS = [
  '国家助学金的申请条件是什么？',
  '家庭经济困难认定分几个等级？',
  '学生请假需要哪些材料？',
  '助学金什么时候发放？',
  '学籍异动怎么办理？',
  '毕业预审需要准备什么？'
]

const GUIDES = [
  { title: '描述你的情况', text: '用日常语言说出你的需求，如“我是大二学生，家里受灾了，想申请助学金”。' },
  { title: '确认事项与材料', text: '助手会识别意图、追问缺失信息，并生成个性化材料清单与办理步骤。' },
  { title: '在线提交与跟踪', text: '表单自动预填学籍信息，提交后可在“我的办件”查看节点进度与提醒。' }
]

function ask(question: string) {
  router.push({ path: '/chat', query: { q: question } })
}
</script>

<template>
  <section>
<div class="guide-grid">
      <div v-for="(guide, index) in GUIDES" :key="guide.title" class="card guide-card">
        <span class="step">{{ index + 1 }}</span>
        <strong>{{ guide.title }}</strong>
        <p>{{ guide.text }}</p>
      </div>
    </div>

    <div class="card faq-card">
      <h3>常见问题 · 点击直接提问</h3>
      <div class="faq-list">
        <button v-for="faq in FAQS" :key="faq" type="button" class="faq" @click="ask(faq)">
          {{ faq }}
        </button>
      </div>
    </div>

    <div class="grid-2">
      <div class="card info-card">
        <h3>反馈与改进</h3>
        <p>
          每条回答下方都有“有帮助 / 没帮助”按钮。选择“没帮助”时可勾选原因（答非所问、依据错误、内容不完整）并留言，
          你的反馈会进入管理端的日志与效果评测，用于持续改进知识库与回答质量。
        </p>
        <el-button type="primary" plain @click="router.push('/chat')">去咨询并反馈</el-button>
      </div>
      <div class="card info-card">
        <h3>人工渠道</h3>
        <ul class="channels">
          <li>学生资助管理中心：工作日 8:30 – 17:30</li>
          <li>所在学院辅导员办公室</li>
          <li>学生事务大厅：行政楼 1 层</li>
        </ul>
        <p class="muted">政策问题请优先咨询智能助手；知识库未覆盖时会明确提示并给出人工渠道。</p>
      </div>
    </div>
  </section>
</template>

<style scoped>
.guide-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 14px;
  margin-bottom: 14px;
}

.guide-card {
  padding: 18px 20px;
  display: grid;
  gap: 8px;
}

.step {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  background: var(--accent-soft);
  color: var(--accent);
  font-weight: 700;
  font-size: 13px;
}

.guide-card strong {
  font-size: 14.5px;
}

.guide-card p {
  margin: 0;
  font-size: 12.5px;
  color: var(--text-2);
  line-height: 1.6;
}

.faq-card {
  padding: 18px 22px;
  margin-bottom: 14px;
}

.faq-card h3 {
  margin: 0 0 14px;
  font-size: 15px;
  font-weight: 650;
}

.faq-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.faq {
  border: 1px solid var(--sep-strong);
  background: var(--surface);
  color: var(--text-2);
  border-radius: 980px;
  padding: 6px 14px;
  font-size: 12.5px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.faq:hover {
  border-color: var(--accent);
  color: var(--accent);
}

.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}

.info-card {
  padding: 18px 22px;
}

.info-card h3 {
  margin: 0 0 10px;
  font-size: 15px;
  font-weight: 650;
}

.info-card p {
  font-size: 12.5px;
  color: var(--text-2);
  line-height: 1.65;
}

.channels {
  margin: 0 0 8px;
  padding-left: 18px;
  font-size: 12.5px;
  color: var(--text-2);
  line-height: 1.9;
}

.muted {
  color: var(--text-3);
  font-size: 11.5px;
}

@media (max-width: 900px) {
  .guide-grid,
  .grid-2 {
    grid-template-columns: 1fr;
  }
}
</style>
