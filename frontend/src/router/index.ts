import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'

interface PageDef {
  path: string
  name: string
  title: string
  sub: string
  phase: string
  menu?: boolean
}

const pages: PageDef[] = [
  { path: '/chat', name: 'chat', title: '智能咨询', sub: '描述你的情况，AI 帮你识别意图、匹配流程、生成材料清单。', phase: 'P2 智能咨询', menu: true },
  { path: '/hall', name: 'hall', title: '办事大厅', sub: '按学生需求组织的事项入口，支持搜索与筛选。', phase: 'P3 办件链路', menu: true },
  { path: '/applications', name: 'applications', title: '我的办件', sub: '查看全部申请记录、材料状态与审批结果。', phase: 'P3 办件链路', menu: true },
  { path: '/knowledge', name: 'knowledge', title: '政策知识库', sub: '128 份政策文件、3,462 条条款，回答可追溯。', phase: 'P1 知识库与 RAG', menu: true },
  { path: '/history', name: 'history', title: '历史会话', sub: '回顾与智办助手的每一次咨询，继续未完成的办理。', phase: 'P2 智能咨询', menu: true },
  { path: '/feedback', name: 'feedback', title: '帮助与反馈', sub: '你的每一条反馈都会用于改进知识库与办理体验。', phase: 'P4 管理端', menu: true },
  { path: '/counselor/students', name: 'counselor-students', title: '我的学生', sub: '查看名下学生基本信息，配置家庭经济困难等级并留存认定记录。', phase: 'C 辅导员工作台', menu: true },
  { path: '/dashboard', name: 'dashboard', title: '数据驾驶舱', sub: '咨询、办理与知识库运行情况总览。', phase: 'P4 管理端', menu: true },
  { path: '/kb-admin', name: 'kb-admin', title: '知识库管理', sub: '政策文件解析、条款切分、向量化入库与失效标记。', phase: 'P1 知识库与 RAG', menu: true },
  { path: '/process-config', name: 'process-config', title: '流程配置', sub: '维护事项规则、办理节点、承办部门与时限。', phase: 'P4 管理端', menu: true },
  { path: '/agent-config', name: 'agent-config', title: 'Agent 配置', sub: '配置大模型服务、API Key、检索策略与提示词，保存后即时生效。', phase: 'P4 管理端', menu: true },
  { path: '/unmatched', name: 'unmatched', title: '未命中问题分析', sub: '检索缺口聚类与一键补充知识。', phase: 'P4 管理端', menu: true },
  { path: '/logs', name: 'logs', title: '日志与效果评测', sub: '问答日志、引用溯源与四组对照评测。', phase: 'P5 评测与压测', menu: true },
  { path: '/system/users', name: 'system-users', title: '用户与权限', sub: '学生、教师与管理员账号及角色菜单分配。', phase: 'P4 管理端', menu: true },
  { path: '/process-detail', name: 'process-detail', title: '事项详情', sub: '适用对象、办理步骤、承办部门与材料清单。', phase: 'P3 办件链路' },
  { path: '/materials', name: 'materials', title: '材料清单', sub: '按身份生成的个性化清单，免提交项自动归集。', phase: 'P3 办件链路' },
  { path: '/form', name: 'form', title: '表单填报', sub: '学籍信息自动预填，支持导出 Word / PDF。', phase: 'P3 办件链路' },
  { path: '/progress', name: 'progress', title: '办理进度', sub: '实时跟踪审批节点与材料状态。', phase: 'P3 办件链路' },
  { path: '/policy-detail', name: 'policy-detail', title: '政策详情', sub: '条款定位、引用高亮与就本文问 AI。', phase: 'P1 知识库与 RAG' }
]

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/LoginView.vue'),
    meta: { public: true, title: '登录' }
  },
  {
    path: '/',
    component: () => import('@/layouts/MainLayout.vue'),
    redirect: '/chat',
    children: pages.map((page) => ({
      path: page.path,
      name: page.name,
      component: page.name === 'kb-admin'
        ? () => import('@/views/KnowledgeAdminView.vue')
        : page.name === 'chat'
          ? () => import('@/views/ChatView.vue')
          : page.name === 'hall'
            ? () => import('@/views/HallView.vue')
            : page.name === 'applications'
              ? () => import('@/views/ApplicationsView.vue')
              : page.name === 'progress'
                ? () => import('@/views/ProgressView.vue')
                : page.name === 'dashboard'
                  ? () => import('@/views/DashboardView.vue')
                  : page.name === 'process-config'
                    ? () => import('@/views/ProcessConfigView.vue')
                    : page.name === 'unmatched'
                      ? () => import('@/views/UnmatchedView.vue')
                      : page.name === 'logs'
                        ? () => import('@/views/LogsView.vue')
                        : page.name === 'knowledge'
                          ? () => import('@/views/KnowledgeBrowseView.vue')
                          : page.name === 'history'
                            ? () => import('@/views/HistoryView.vue')
                            : page.name === 'feedback'
                              ? () => import('@/views/HelpFeedbackView.vue')
                              : page.name === 'counselor-students'
                                ? () => import('@/views/CounselorStudentsView.vue')
                                : page.name === 'system-users'
                                ? () => import('@/views/SystemUsersView.vue')
                                : page.name === 'agent-config'
                                  ? () => import('@/views/AgentConfigView.vue')
                                : page.name === 'process-detail'
                  ? () => import('@/views/ProcessDetailView.vue')
                  : page.name === 'materials'
                    ? () => import('@/views/MaterialsView.vue')
                    : page.name === 'form'
                      ? () => import('@/views/FormView.vue')
                      : () => import('@/views/PlaceholderView.vue'),
      meta: { title: page.title, sub: page.sub, phase: page.phase, menu: page.menu === true }
    }))
  },
  { path: '/:pathMatch(.*)*', redirect: '/' }
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 })
})

router.beforeEach((to) => {
  const auth = useAuthStore()
  if (to.meta.public) {
    if (to.name === 'login' && auth.isLoggedIn) {
      return { path: '/' }
    }
    return true
  }
  if (!auth.isLoggedIn) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  if (to.meta.menu) {
    const paths = auth.menuItems.map((item) => item.path)
    if (!paths.includes(to.path)) {
      const fallback = paths[0]
      if (!fallback) {
        auth.clear()
        ElMessage.error('当前账号没有可访问的菜单，请联系管理员')
        return { name: 'login' }
      }
      return { path: fallback }
    }
  }
  return true
})

router.afterEach((to) => {
  const title = (to.meta.title as string | undefined) ?? '智办校园'
  document.title = `${title} · 智办校园`
})

export default router
