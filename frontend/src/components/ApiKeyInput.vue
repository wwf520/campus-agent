<script setup lang="ts">
import type { AgentApiKeyState } from '@/api/agentConfig'

const props = defineProps<{
  state: AgentApiKeyState
  modelValue: string
  clear: boolean
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
  (e: 'update:clear', value: boolean): void
}>()

function onInput(value: string) {
  emit('update:modelValue', value)
  if (value) emit('update:clear', false)
}

function clearKey() {
  emit('update:modelValue', '')
  emit('update:clear', true)
}

function placeholder() {
  if (props.clear) return '保存后将清除自定义 Key，回退环境变量配置'
  if (props.state.hasKey) return `已配置：${props.state.masked}（留空保持不变）`
  return '未配置，请输入 API Key'
}

function sourceText() {
  if (props.state.source === 'db') return '页面自定义'
  if (props.state.source === 'env') return '来自环境变量'
  return '未配置'
}

function sourceTone() {
  if (props.state.source === 'db') return 'pill--accent'
  if (props.state.source === 'env') return 'pill--ok'
  return ''
}
</script>

<template>
  <div class="api-key-input">
    <div class="key-row">
      <el-input
        :model-value="modelValue"
        type="password"
        show-password
        autocomplete="new-password"
        :placeholder="placeholder()"
        :disabled="clear"
        @update:model-value="onInput"
      />
      <el-button
        v-if="state.source === 'db' && !clear"
        size="small"
        @click="clearKey"
      >清除自定义</el-button>
      <el-button v-if="clear" size="small" type="warning" plain @click="emit('update:clear', false)">
        撤销清除
      </el-button>
    </div>
    <div class="key-meta">
      <span class="pill" :class="sourceTone()">{{ sourceText() }}</span>
      <span class="muted">{{ state.hasKey ? '当前生效：' + state.masked : '尚未配置可用的 API Key' }}</span>
    </div>
  </div>
</template>

<style scoped>
.key-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}

.key-row .el-input {
  flex: 1;
  min-width: 0;
}

.key-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-top: 7px;
}

.muted {
  color: var(--text-3);
  font-size: 12px;
}
</style>
