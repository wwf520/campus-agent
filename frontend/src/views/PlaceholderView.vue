<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'

const route = useRoute()
const title = computed(() => (route.meta.title as string) ?? '页面')
const sub = computed(() => (route.meta.sub as string) ?? '')
const phase = computed(() => (route.meta.phase as string) ?? '')
</script>

<template>
  <section>
<div class="card placeholder-card">
      <div class="ph-icon"><AppIcon name="sparkles" :size="22" /></div>
      <h2>页面骨架已就绪</h2>
      <p>该页面的业务组件将在「{{ phase }}」中按开发计划接入；路由守卫、动态菜单与主题已生效。</p>
      <div class="skeleton-grid">
        <div class="sk-line w40" />
        <div class="sk-line" />
        <div class="sk-line w80" />
        <div class="sk-block" />
      </div>
    </div>
  </section>
</template>
