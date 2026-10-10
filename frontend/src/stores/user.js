import { defineStore } from 'pinia'

const TOKEN_KEY = 'treehole_token'
const USER_KEY = 'treehole_user'

export const useUserStore = defineStore('user', {
  state: () => {
    const saved = JSON.parse(localStorage.getItem(USER_KEY) || 'null')
    return {
      token: localStorage.getItem(TOKEN_KEY) || '',
      userId: saved?.userId ?? null,
      role: saved?.role ?? '',
      school: saved?.school ?? '',
      status: saved?.status ?? '',
    }
  },
  getters: {
    isLoggedIn: (state) => !!state.token,
    isStaff: (state) => state.role === 'auditor' || state.role === 'admin',
  },
  actions: {
    // data: 登录/注册接口响应的 data 字段（接口文档 3.1.1/3.1.2）
    setLogin(data) {
      this.token = data.token
      this.userId = data.userId
      this.role = data.role
      this.school = data.school
      this.status = data.status
      localStorage.setItem(TOKEN_KEY, data.token)
      localStorage.setItem(
        USER_KEY,
        JSON.stringify({ userId: data.userId, role: data.role, school: data.school, status: data.status })
      )
    },
    clear() {
      this.token = ''
      this.userId = null
      this.role = ''
      this.school = ''
      this.status = ''
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem(USER_KEY)
    },
  },
})
