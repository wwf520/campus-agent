<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import * as echarts from 'echarts'
import { fetchDashboard, type DashboardData } from '@/api/dashboard'

const data = ref<DashboardData | null>(null)
const loading = ref(false)
const trendRef = ref<HTMLDivElement>()
const statusRef = ref<HTMLDivElement>()
const intentRef = ref<HTMLDivElement>()
const topRef = ref<HTMLDivElement>()
let charts: echarts.ECharts[] = []

const PALETTE = ['#0071e3', '#34c759', '#ff9f0a', '#af52de', '#ff375f', '#5ac8fa']

async function load() {
  loading.value = true
  try {
    const response = await fetchDashboard()
    data.value = response.data.data
    await new Promise((resolve) => setTimeout(resolve, 30))
    renderCharts()
  } finally {
    loading.value = false
  }
}

function disposeCharts() {
  charts.forEach((chart) => chart.dispose())
  charts = []
}

function initChart(target: HTMLDivElement | undefined, option: echarts.EChartsOption) {
  if (!target) return
  const chart = echarts.init(target)
  chart.setOption(option)
  charts.push(chart)
}

function renderCharts() {
  if (!data.value) return
  disposeCharts()
  const trend = data.value.trend

  initChart(trendRef.value, {
    color: ['#0071e3', '#34c759'],
    tooltip: { trigger: 'axis' },
    legend: { data: ['咨询消息', '办件提交'], top: 0, right: 8, itemWidth: 14 },
    grid: { left: 36, right: 16, top: 40, bottom: 28 },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: trend.dates,
      axisLine: { lineStyle: { color: 'rgba(128,128,128,0.3)' } },
      axisTick: { show: false }
    },
    yAxis: {
      type: 'value',
      minInterval: 1,
      splitLine: { lineStyle: { color: 'rgba(128,128,128,0.15)' } }
    },
    series: [
      {
        name: '咨询消息',
        type: 'line',
        smooth: true,
        symbolSize: 6,
        data: trend.consult,
        areaStyle: { opacity: 0.12 }
      },
      {
        name: '办件提交',
        type: 'line',
        smooth: true,
        symbolSize: 6,
        data: trend.application,
        areaStyle: { opacity: 0.12 }
      }
    ]
  })

  if (data.value.statusDistribution.length) {
    initChart(statusRef.value, {
      color: PALETTE,
      tooltip: { trigger: 'item', formatter: '{b}：{c}（{d}%）' },
      legend: { bottom: 0, itemWidth: 10, itemHeight: 10 },
      series: [
        {
          name: '办件状态',
          type: 'pie',
          radius: ['42%', '66%'],
          center: ['50%', '44%'],
          itemStyle: { borderRadius: 6, borderColor: 'transparent', borderWidth: 2 },
          label: { show: false },
          data: data.value.statusDistribution
        }
      ]
    })
  }

  if (data.value.intentDistribution.length) {
    initChart(intentRef.value, {
      color: PALETTE,
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      grid: { left: 76, right: 22, top: 12, bottom: 22 },
      xAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: 'rgba(128,128,128,0.15)' } } },
      yAxis: {
        type: 'category',
        inverse: true,
        data: data.value.intentDistribution.map((item) => item.name),
        axisTick: { show: false },
        axisLine: { show: false }
      },
      series: [
        {
          name: '问题数',
          type: 'bar',
          barWidth: 14,
          itemStyle: { borderRadius: [4, 4, 4, 4] },
          data: data.value.intentDistribution.map((item) => item.value)
        }
      ]
    })
  }

  if (data.value.topItems.length) {
    initChart(topRef.value, {
      color: ['#0071e3'],
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      grid: { left: 96, right: 26, top: 12, bottom: 22 },
      xAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: 'rgba(128,128,128,0.15)' } } },
      yAxis: {
        type: 'category',
        inverse: true,
        data: data.value.topItems.map((item) => item.name),
        axisTick: { show: false },
        axisLine: { show: false }
      },
      series: [
        {
          name: '办件量',
          type: 'bar',
          barWidth: 14,
          itemStyle: { borderRadius: [4, 4, 4, 4] },
          data: data.value.topItems.map((item) => item.value)
        }
      ]
    })
  }
}

function handleResize() {
  charts.forEach((chart) => chart.resize())
}

onMounted(() => {
  load()
  window.addEventListener('resize', handleResize)
})

onBeforeUnmount(() => {
  disposeCharts()
  window.removeEventListener('resize', handleResize)
})
</script>

<template>
  <section v-loading="loading">
<template v-if="data">
      <div class="metric-grid">
        <div class="card metric-card">
          <span class="metric-label">咨询会话</span>
          <strong class="metric-value">{{ data.metrics.consultTotal }}</strong>
          <span class="metric-foot">近 7 天新增 {{ data.metrics.consultWeek }} 个会话</span>
        </div>
        <div class="card metric-card">
          <span class="metric-label">办件总量</span>
          <strong class="metric-value">{{ data.metrics.applicationTotal }}</strong>
          <span class="metric-foot">近 7 天提交 {{ data.metrics.applicationWeek }} 件</span>
        </div>
        <div class="card metric-card">
          <span class="metric-label">检索命中率</span>
          <strong class="metric-value">
            {{ data.metrics.hitRate == null ? '—' : data.metrics.hitRate + '%' }}
          </strong>
          <span class="metric-foot">
            基于 {{ data.metrics.hitLogTotal }} 条问答日志（命中 {{ data.metrics.hitLogHit }}）
          </span>
        </div>
        <div class="card metric-card">
          <span class="metric-label">平均办理时限</span>
          <strong class="metric-value">{{ data.metrics.avgHandleText }}</strong>
          <span class="metric-foot">已完结办件的平均办结耗时</span>
        </div>
      </div>

      <div class="card section">
        <h3>近 7 天咨询与办理趋势</h3>
        <div ref="trendRef" class="chart chart-trend" />
      </div>

      <div class="grid-2">
        <div class="card section">
          <h3>办件状态分布</h3>
          <div v-if="data.statusDistribution.length" ref="statusRef" class="chart chart-mid" />
          <p v-else class="empty-text">暂无办件数据</p>
        </div>
        <div class="card section">
          <h3>咨询意图分布</h3>
          <div v-if="data.intentDistribution.length" ref="intentRef" class="chart chart-mid" />
          <p v-else class="empty-text">暂无咨询数据</p>
        </div>
      </div>

      <div class="grid-2">
        <div class="card section">
          <h3>热门事项 Top5</h3>
          <div v-if="data.topItems.length" ref="topRef" class="chart chart-mid" />
          <p v-else class="empty-text">暂无办件数据</p>
        </div>
        <div class="card section">
          <h3>运行概况</h3>
          <div class="extra-list">
            <div class="extra-row">
              <span>知识库文档</span>
              <strong>{{ data.extras.kbActive }} / {{ data.extras.kbTotal }} 生效</strong>
            </div>
            <div class="extra-row">
              <span>回答反馈</span>
              <strong>
                {{ data.extras.feedbackTotal }} 条（好评 {{ data.extras.feedbackHelpful }}）
              </strong>
            </div>
            <div class="extra-row">
              <span>数据生成时间</span>
              <strong>{{ new Date(data.generatedAt).toLocaleString('zh-CN', { hour12: false }) }}</strong>
            </div>
          </div>
        </div>
      </div>
    </template>
  </section>
</template>

<style scoped>
.metric-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 14px;
  margin-bottom: 14px;
}

.metric-card {
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.metric-label {
  font-size: 12.5px;
  color: var(--text-2);
  font-weight: 600;
}

.metric-value {
  font-size: 30px;
  font-weight: 700;
  letter-spacing: -0.5px;
  line-height: 1.1;
}

.metric-foot {
  font-size: 11.5px;
  color: var(--text-3);
}

.section {
  padding: 18px 22px;
  margin-bottom: 14px;
}

.section h3 {
  margin: 0 0 12px;
  font-size: 15px;
  font-weight: 650;
}

.chart-trend {
  height: 268px;
}

.chart-mid {
  height: 240px;
}

.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}

.extra-list {
  display: grid;
  gap: 12px;
  padding-top: 4px;
}

.extra-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 14px;
  border-radius: 10px;
  background: var(--surface-sunken);
  font-size: 13px;
  color: var(--text-2);
}

.extra-row strong {
  color: var(--text);
  font-weight: 600;
}

.empty-text {
  color: var(--text-3);
  font-size: 13px;
  margin: 0;
}

@media (max-width: 1080px) {
  .metric-grid {
    grid-template-columns: repeat(2, 1fr);
  }
}

@media (max-width: 820px) {
  .grid-2 {
    grid-template-columns: 1fr;
  }

  .metric-grid {
    grid-template-columns: 1fr;
  }
}
</style>
