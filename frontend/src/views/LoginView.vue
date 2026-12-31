<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import AppIcon from '@/components/AppIcon.vue'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

const form = reactive({ username: '', password: '' })
const loading = ref(false)
const quickLoading = ref('')

interface QuickAccount {
  name: string
  username: string
  password: string
  desc: string
}

const quickGroups: Array<{ label: string; accounts: QuickAccount[] }> = [
  {
    label: '学生（申请人）',
    accounts: [
      { name: '李文锐', username: '2025520537', password: 'Student@2026', desc: '申请人 · 2023级' },
      { name: '王小明', username: '2025520538', password: 'Student@2026', desc: '申请人 · 2023级' }
    ]
  },
  {
    label: '辅导员（辅导员审批）',
    accounts: [
      { name: '王辅导员', username: 'T2026001', password: 'Teacher@2026', desc: '辅导员 · 负责李文锐' },
      { name: '郑老师', username: 'T2026006', password: 'Teacher@2026', desc: '辅导员 · 负责王小明' }
    ]
  },
  {
    label: '审核阶段教师与管理员',
    accounts: [
      { name: '李老师', username: 'T2026003', password: 'Teacher@2026', desc: '学院初审 / 学院备案' },
      { name: '周老师', username: 'T2026004', password: 'Teacher@2026', desc: '学校复审 / 结果公示' },
      { name: '吴老师', username: 'T2026005', password: 'Teacher@2026', desc: '资助发放' },
      { name: '管理员', username: 'ADMIN001', password: 'Admin@2026', desc: '管理端 · 全部权限' }
    ]
  }
]

async function submit() {
  if (!form.username || !form.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    await auth.login(form.username, form.password)
    ElMessage.success('登录成功')
    router.replace((route.query.redirect as string) || '/')
  } catch {
    // 错误提示由 HTTP 拦截器统一处理
  } finally {
    loading.value = false
  }
}

async function quickLogin(account: QuickAccount) {
  if (quickLoading.value || loading.value) {
    return
  }
  quickLoading.value = account.username
  form.username = account.username
  form.password = account.password
  try {
    await auth.login(account.username, account.password)
    ElMessage.success(`已以「${account.name}」身份登录`)
    router.replace((route.query.redirect as string) || '/')
  } catch {
    // 错误提示由 HTTP 拦截器统一处理
  } finally {
    quickLoading.value = ''
  }
}
</script>

<template>
  <div class="login-page">
    <section class="login-brand">
      <div class="brand">
        <div class="brand-mark"><AppIcon name="sparkles" :size="20" /></div>
        <div>
          <div class="brand-name">智办校园</div>
          <div class="brand-sub">高校学生事务智能办理平台</div>
        </div>
      </div>

      <div class="login-thesis">
        <h1>一句话，<br />把事办明白。</h1>
        <p class="lede">
          政策问答、流程匹配、材料清单、办件审批与进度跟踪，收敛为同一个自然语言入口。
          回答均有条款依据，办理全程可追踪。
        </p>
        <div class="login-points">
          <div class="login-point">
            <span class="dot"><AppIcon name="book" :size="13" /></span>
            条款级引用：文件名 + 条款号可回溯
          </div>
          <div class="login-point">
            <span class="dot"><AppIcon name="flow" :size="13" /></span>
            流程匹配：按身份生成材料清单与分步指引
          </div>
          <div class="login-point">
            <span class="dot"><AppIcon name="check" :size="13" /></span>
            全流程跟踪：节点提醒与进度透明
          </div>
        </div>
      </div>
    </section>

    <section class="login-side">
      <div class="card login-card">
        <h2>登录</h2>
        <p class="hint">学生请使用学号，教师与管理员使用工号。</p>

        <form class="login-form" @submit.prevent="submit">
          <div>
            <label class="field-label" for="username">学号 / 工号</label>
            <el-input
              id="username"
              v-model="form.username"
              size="large"
              placeholder="例如 2025520537"
              autocomplete="username"
            />
          </div>
          <div>
            <label class="field-label" for="password">密码</label>
            <el-input
              id="password"
              v-model="form.password"
              size="large"
              type="password"
              show-password
              placeholder="请输入密码"
              autocomplete="current-password"
              @keyup.enter="submit"
            />
          </div>
          <el-button class="login-submit" type="primary" native-type="submit" :loading="loading">
            登录
          </el-button>
        </form>

        <div class="quick-login">
          <div class="quick-login-head">
            <span class="quick-login-title">快捷登录 · 审批流程账号</span>
            <span class="quick-login-tip">点击按钮直接登录</span>
          </div>
          <div v-for="group in quickGroups" :key="group.label" class="quick-group">
            <div class="quick-group-label">{{ group.label }}</div>
            <div class="quick-grid">
              <button
                v-for="account in group.accounts"
                :key="account.username"
                type="button"
                class="quick-account"
                :disabled="!!quickLoading || loading"
                :title="`${account.username} / ${account.password}`"
                @click="quickLogin(account)"
              >
                <span class="qa-name">
                  {{ account.name }}
                  <em v-if="quickLoading === account.username" class="qa-loading">登录中…</em>
                </span>
                <span class="qa-desc">{{ account.desc }}</span>
                <span class="qa-account">{{ account.username }}</span>
              </button>
            </div>
          </div>
        </div>
      </div>
    </section>
  </div>
</template>
