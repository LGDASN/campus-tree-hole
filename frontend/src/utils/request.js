import axios from 'axios'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'

// 全项目唯一的 axios 实例（《项目结构文档.md》3.2：禁止散落其他 axios 实例）
const request = axios.create({
  baseURL: '/api/v1',
  timeout: 10000,
})

// 请求拦截：JWT 注入
request.interceptors.request.use((config) => {
  const userStore = useUserStore()
  if (userStore.token) {
    config.headers.Authorization = `Bearer ${userStore.token}`
  }
  return config
})

// 10002 / HTTP 401 跳登录：用 window.location 而非 router.push ——
// 避免 request → router → views → api → request 的循环 import，且整页刷新能清空全部内存态
function redirectToLogin() {
  const current = window.location.pathname + window.location.search
  if (!current.startsWith('/login')) {
    window.location.href = `/login?redirect=${encodeURIComponent(current)}`
  }
}

// 响应拦截：解包 { code, message, data }
request.interceptors.response.use(
  (response) => {
    const { code, message, data } = response.data
    if (code === 0) {
      return data
    }
    if (code === 10002) {
      const userStore = useUserStore()
      userStore.clear()
      ElMessage.warning(message || '登录已过期，请重新登录')
      redirectToLogin()
      return Promise.reject(new Error(message))
    }
    // 其余错误码：直读后端 message 展示（错误码与技术术语不出现在页面上，NFR-U-004）
    ElMessage.error(message || '操作失败')
    return Promise.reject(new Error(message))
  },
  (error) => {
    if (error.response?.status === 401) {
      const userStore = useUserStore()
      userStore.clear()
      ElMessage.warning('登录已过期，请重新登录')
      redirectToLogin()
    } else if (!error.response) {
      ElMessage.error('网络连接失败，请确认后端服务已启动')
    } else {
      ElMessage.error('请求失败，请稍后重试')
    }
    return Promise.reject(error)
  }
)

// mock 数据层（文档 4.3「后端未就绪时前端先写 Mock」）：
// dev 默认开启，设 VITE_USE_MOCK=false 切回真实后端；生产构建仅在显式 VITE_USE_MOCK=true 时包含
if (import.meta.env.DEV && import.meta.env.VITE_USE_MOCK !== 'false') {
  const { mockAdapter } = await import('../mock/adapter')
  request.defaults.adapter = mockAdapter
}

export default request
