import { beforeEach, describe, expect, it } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useUserStore } from './user'

// 手写 localStorage mock(node 环境无浏览器 API)
const ls = new Map()
beforeEach(() => {
  setActivePinia(createPinia())
  ls.clear()
  globalThis.localStorage = {
    getItem: (k) => (ls.has(k) ? ls.get(k) : null),
    setItem: (k, v) => ls.set(k, String(v)),
    removeItem: (k) => ls.delete(k),
  }
})

describe('stores/user', () => {
  it('setLogin 持久化 token 与用户信息', () => {
    const s = useUserStore()
    s.setLogin({ token: 't1', userId: 1, role: 'user', school: '演示大学', status: 'normal' })
    expect(s.isLoggedIn).toBe(true)
    expect(ls.get('treehole_token')).toBe('t1')
    expect(JSON.parse(ls.get('treehole_user')).school).toBe('演示大学')
  })

  it('clear 清空状态与本地存储', () => {
    const s = useUserStore()
    s.setLogin({ token: 't1', userId: 1, role: 'user', school: '演示大学', status: 'normal' })
    s.clear()
    expect(s.isLoggedIn).toBe(false)
    expect(ls.has('treehole_token')).toBe(false)
    expect(ls.has('treehole_user')).toBe(false)
  })

  it('isStaff 只对 auditor/admin 为真', () => {
    const s = useUserStore()
    s.role = 'auditor'
    expect(s.isStaff).toBe(true)
    s.role = 'user'
    expect(s.isStaff).toBe(false)
  })
})
