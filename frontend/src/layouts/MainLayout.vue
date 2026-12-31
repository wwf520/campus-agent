<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { changePasswordApi } from '@/api/auth'
import AppIcon from '@/components/AppIcon.vue'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const navOpen = ref(false)
const isDark = ref(document.documentElement.classList.contains('dark'))

const pwdOpen = ref(false)
const pwdSaving = ref(false)
const pwdForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })

function openPasswordDialog() {
  pwdForm.oldPassword = ''
  pwdForm.newPassword = ''
  pwdForm.confirmPassword = ''
  pwdOpen.value = true
}

async function submitPassword() {
  if (!pwdForm.oldPassword || !pwdForm.newPassword) {
    ElMessage.warning('请填写原密码与新密码')
    return
  }
  if (!/^(?=.*[A-Za-z])(?=.*\d).{8,32}$/.test(pwdForm.newPassword)) {
    ElMessage.warning('新密码需 8-32 位且同时包含字母和数字')
    return
  }
  if (pwdForm.newPassword !== pwdForm.confirmPassword) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  pwdSaving.value = true
  try {
    const response = await changePasswordApi({
      oldPassword: pwdForm.oldPassword,
      newPassword: pwdForm.newPassword
    })
    const revoked = response.data.data?.revokedSessions ?? 0
    ElMessage.success(revoked > 0 ? `密码已修改，已退出其他 ${revoked} 个登录会话` : '密码修改成功')
    pwdOpen.value = false
  } catch {
    // 错误提示由 HTTP 拦截器统一处理
  } finally {
    pwdSaving.value = false
  }
}

const groups = computed(() =>
  [
    { key: 'student', title: '咨询与办理', items: auth.studentMenus },
    { key: 'admin', title: '管理控制台', items: auth.adminMenus }
  ].filter((group) => group.items.length > 0)
)

const roleLabel = computed(() => {
  const names = auth.user?.roleNames ?? []
  if (names.length) return names.join(' / ')
  const roles = auth.user?.roles ?? []
  const known: Record<string, string> = { ADMIN: '管理员', STAFF: '业务教师', STUDENT: '学生' }
  if (roles.length) return roles.map((code) => known[code] || code).join(' / ')
  return '用户'
})

const avatarText = computed(() => (auth.user?.realName || '智').slice(0, 1))

function toggleTheme() {
  isDark.value = !isDark.value
  document.documentElement.classList.toggle('dark', isDark.value)
  localStorage.setItem('campus_theme', isDark.value ? 'dark' : 'light')
}

async function handleLogout() {
  await auth.logout()
  router.replace('/login')
}

watch(
  () => route.fullPath,
  () => {
    navOpen.value = false
  }
)
</script>

<template>
  <div class="app-shell">
    <aside class="sidebar" :class="{ 'is-open': navOpen }">
      <div class="brand">
        <div class="brand-mark"><AppIcon name="sparkles" :size="20" /></div>
        <div>
          <div class="brand-name">智办校园</div>
          <div class="brand-sub">学生事务智能办理</div>
        </div>
      </div>

      <nav class="nav">
        <template v-for="group in groups" :key="group.key">
          <div class="nav-heading">{{ group.title }}</div>
          <router-link
            v-for="item in group.items"
            :key="item.path"
            :to="item.path"
            class="nav-item"
            :class="{ 'is-on': route.path === item.path }"
          >
            <AppIcon :name="item.icon" :size="17" />
            {{ item.name }}
          </router-link>
        </template>
      </nav>

      <div class="sidebar-foot">
        <div class="user-card">
          <div class="avatar">{{ avatarText }}</div>
          <div class="user-meta" :title="`${auth.user?.realName || '未登录'} · ${roleLabel}`">
            <div class="u-name">{{ auth.user?.realName || '未登录' }}</div>
            <div class="u-sub">{{ roleLabel }}</div>
          </div>
          <div class="user-actions">
            <button class="icon-btn" :aria-label="isDark ? '切换到浅色' : '切换到深色'" @click="toggleTheme">
              <AppIcon :name="isDark ? 'sun' : 'moon'" :size="16" />
            </button>
            <button class="icon-btn" aria-label="修改密码" @click="openPasswordDialog">
              <AppIcon name="key" :size="16" />
            </button>
            <button class="icon-btn" aria-label="退出登录" @click="handleLogout">
              <AppIcon name="logout" :size="16" />
            </button>
          </div>
        </div>
      </div>
    </aside>

    <div v-if="navOpen" class="scrim" @click="navOpen = false" />

    <div class="main">
      <header class="mobilebar">
        <div class="brand-mark"><AppIcon name="sparkles" :size="18" /></div>
        <div class="mb-title">智办校园</div>
        <button class="icon-btn" aria-label="打开导航" @click="navOpen = true">
          <AppIcon name="menu" :size="18" />
        </button>
      </header>

      <main class="content">
        <router-view v-slot="{ Component }">
          <transition name="page" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </main>
    </div>

    <el-dialog v-model="pwdOpen" title="修改密码" width="400px" :close-on-click-modal="false" append-to-body>
      <el-form label-position="top" @submit.prevent="submitPassword">
        <el-form-item label="原密码">
          <el-input v-model="pwdForm.oldPassword" type="password" show-password autocomplete="current-password" />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input
            v-model="pwdForm.newPassword"
            type="password"
            show-password
            placeholder="8-32 位，需同时包含字母和数字"
            autocomplete="new-password"
          />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input v-model="pwdForm.confirmPassword" type="password" show-password autocomplete="new-password" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pwdOpen = false">取消</el-button>
        <el-button type="primary" :loading="pwdSaving" @click="submitPassword">确认修改</el-button>
      </template>
    </el-dialog>
  </div>
</template>
