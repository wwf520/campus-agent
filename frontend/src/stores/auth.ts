import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { ElMessage } from 'element-plus'
import { loginApi, logoutApi } from '@/api/auth'
import { fetchMyMenus } from '@/api/menu'
import type { MenuNode, UserInfo } from '@/types/api'
import { sectionOf, type MenuItem } from '@/config/menus'

const TOKEN_KEY = 'campus_token'
const USER_KEY = 'campus_user'
const MENU_KEY = 'campus_menus'

function readJson<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key)
    return raw ? (JSON.parse(raw) as T) : fallback
  } catch {
    return fallback
  }
}

export const useAuthStore = defineStore('auth', () => {
  const token = ref(localStorage.getItem(TOKEN_KEY) || '')
  const user = ref<UserInfo | null>(readJson<UserInfo | null>(USER_KEY, null))
  const menuNodes = ref<MenuNode[]>(readJson<MenuNode[]>(MENU_KEY, []))

  const isLoggedIn = computed(() => Boolean(token.value))

  const menuItems = computed<MenuItem[]>(() =>
    menuNodes.value.map((node) => ({
      path: node.path,
      name: node.name,
      icon: node.icon || 'grid',
      section: sectionOf(node.path)
    }))
  )

  const studentMenus = computed(() => menuItems.value.filter((item) => item.section === 'student'))
  const adminMenus = computed(() => menuItems.value.filter((item) => item.section === 'admin'))

  function persist() {
    localStorage.setItem(TOKEN_KEY, token.value)
    localStorage.setItem(USER_KEY, JSON.stringify(user.value))
    localStorage.setItem(MENU_KEY, JSON.stringify(menuNodes.value))
  }

  async function loadMenus() {
    try {
      const response = await fetchMyMenus()
      menuNodes.value = response.data.data
      persist()
    } catch {
      menuNodes.value = []
      persist()
      ElMessage.error('菜单加载失败，请稍后刷新页面或重新登录')
    }
  }

  async function login(username: string, password: string) {
    const response = await loginApi({ username, password })
    const result = response.data.data
    token.value = result.token
    user.value = result.user
    persist()
    await loadMenus()
  }

  function clear() {
    token.value = ''
    user.value = null
    menuNodes.value = []
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USER_KEY)
    localStorage.removeItem(MENU_KEY)
  }

  async function logout() {
    try {
      await logoutApi()
    } catch {
      // 会话已失效时忽略
    } finally {
      clear()
    }
  }

  return {
    token,
    user,
    menuNodes,
    menuItems,
    studentMenus,
    adminMenus,
    isLoggedIn,
    login,
    loadMenus,
    logout,
    clear
  }
})
