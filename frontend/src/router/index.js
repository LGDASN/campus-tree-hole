import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'

const routes = [
  {
    path: '/',
    component: () => import('@/layouts/UserLayout.vue'),
    children: [
      { path: '', redirect: '/home' },
      { path: 'home', name: 'Home', component: () => import('@/views/home/Home.vue'), meta: { title: '首页' } },
      {
        path: 'posts/:id',
        name: 'PostDetail',
        component: () => import('@/views/post/PostDetail.vue'),
        meta: { title: '树洞详情' }, // 游客可访问（开发流程文档 3.3）
      },
      {
        path: 'publish',
        name: 'Publish',
        component: () => import('@/views/post/Publish.vue'),
        meta: { title: '发布树洞', requiresAuth: true },
      },
      {
        path: 'profile',
        name: 'Profile',
        component: () => import('@/views/user/Profile.vue'),
        meta: { title: '个人中心', requiresAuth: true },
      },
      {
        path: 'settings',
        name: 'Settings',
        component: () => import('@/views/user/Settings.vue'),
        meta: { title: '隐私设置', requiresAuth: true },
      },
      {
        path: 'notifications',
        name: 'Notifications',
        component: () => import('@/views/user/NotificationsView.vue'),
        meta: { title: '通知中心', requiresAuth: true },
      },
      {
        path: 'my-reports',
        name: 'MyReports',
        component: () => import('@/views/report/MyReports.vue'),
        meta: { title: '我的举报', requiresAuth: true },
      },
      {
        path: 'my-posts',
        name: 'MyPosts',
        component: () => import('@/views/user/MyPosts.vue'),
        meta: { title: '我的树洞', requiresAuth: true },
      },
      {
        path: 'my-comments',
        name: 'MyComments',
        component: () => import('@/views/user/MyComments.vue'),
        meta: { title: '我的评论', requiresAuth: true },
      },
      {
        path: 'my-favorites',
        name: 'MyFavorites',
        component: () => import('@/views/user/MyFavorites.vue'),
        meta: { title: '我的收藏', requiresAuth: true },
      },
    ],
  },
  { path: '/login', name: 'Login', component: () => import('@/views/auth/Login.vue'), meta: { title: '登录' } },
  { path: '/register', name: 'Register', component: () => import('@/views/auth/Register.vue'), meta: { title: '注册' } },
  { path: '/agreement', name: 'Agreement', component: () => import('@/views/auth/Agreement.vue'), meta: { title: '社区公约与隐私政策' } },
  {
    path: '/admin',
    redirect: '/admin/audit',
    component: () => import('@/layouts/AdminLayout.vue'),
    children: [
      {
        path: 'audit',
        name: 'AuditQueue',
        component: () => import('@/views/admin/AuditQueue.vue'),
        meta: { title: '审核队列', requiresAuth: true, roles: ['auditor', 'admin'] },
      },
      {
        path: 'audit/:id',
        name: 'AuditDetail',
        component: () => import('@/views/admin/AuditDetail.vue'),
        meta: { title: '任务处置', requiresAuth: true, roles: ['auditor', 'admin'] },
      },
      {
        // ⭐ 内容处置已改为「窗口」形式（AdminLayout 里的 ContentDispositionDialog）。
        //    这里保留旧地址的重定向，避免历史链接/AI 识别结果页的旧跳转发 404：
        //    /admin/disposition?id=123 → /admin/audit?dispose=123，由布局监听后打开弹窗。
        path: 'disposition',
        redirect: (to) => {
          const query = { ...to.query }
          const id = query.id
          delete query.id
          if (id) query.dispose = String(id)
          return { path: '/admin/audit', query }
        },
      },
      {
        path: 'ai-labels',
        name: 'AiLabels',
        component: () => import('@/views/admin/AiLabels.vue'),
        meta: { title: 'AI 识别结果', requiresAuth: true, roles: ['auditor', 'admin'] },
      },
      {
        path: 'words',
        name: 'WordManage',
        component: () => import('@/views/admin/WordManage.vue'),
        meta: { title: '敏感词管理', requiresAuth: true, roles: ['admin'] },
      },
      {
        path: 'users',
        name: 'UserManage',
        component: () => import('@/views/admin/UserManage.vue'),
        meta: { title: '用户管理', requiresAuth: true, roles: ['admin'] },
      },
      {
        path: 'schools',
        name: 'SchoolManage',
        component: () => import('@/views/admin/SchoolManage.vue'),
        meta: { title: '学校管理', requiresAuth: true, roles: ['admin'] },
      },
      {
        path: 'logs',
        name: 'OperationLog',
        component: () => import('@/views/admin/OperationLog.vue'),
        meta: { title: '操作日志', requiresAuth: true, roles: ['admin'] },
      },
      {
        path: 'ai',
        name: 'AiConfig',
        component: () => import('@/views/admin/AiConfig.vue'),
        meta: { title: 'AI 配置', requiresAuth: true, roles: ['admin'] },
      },
      {
        path: 'topics',
        name: 'TopicManage',
        component: () => import('@/views/admin/TopicManage.vue'),
        meta: { title: '话题管理', requiresAuth: true, roles: ['admin'] },
      },
      {
        path: 'params',
        name: 'ParamConfig',
        component: () => import('@/views/admin/ParamConfig.vue'),
        meta: { title: '参数配置', requiresAuth: true, roles: ['admin'] },
      },
    ],
  },
  { path: '/:pathMatch(.*)*', redirect: '/home' },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

router.beforeEach((to) => {
  const userStore = useUserStore()
  document.title = to.meta.title ? `${to.meta.title} · 校园树洞` : '校园树洞'

  // 角色校验（与后端三级鉴权注解对应：RequireLogin / RequireAuditor / RequireAdmin）
  if (to.meta.roles) {
    if (!userStore.isLoggedIn) {
      return { path: '/login', query: { redirect: to.fullPath } }
    }
    if (!to.meta.roles.includes(userStore.role)) {
      ElMessage.warning('无权限访问该页面')
      return userStore.role === 'auditor' ? '/admin/audit' : '/home'
    }
  }

  if (to.meta.requiresAuth && !userStore.isLoggedIn) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }

  // 已登录访问登录/注册页 → 按角色分流
  if ((to.path === '/login' || to.path === '/register') && userStore.isLoggedIn) {
    return userStore.role === 'user' ? '/home' : '/admin/audit'
  }

  return true
})

export default router
