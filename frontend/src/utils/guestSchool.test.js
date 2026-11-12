import { beforeEach, describe, expect, it } from 'vitest'
import { getGuestSchool, saveGuestSchool } from './guestSchool'

const ls = new Map()
beforeEach(() => {
  ls.clear()
  globalThis.localStorage = {
    getItem: (k) => (ls.has(k) ? ls.get(k) : null),
    setItem: (k, v) => ls.set(k, String(v)),
    removeItem: (k) => ls.delete(k),
  }
})

describe('utils/guestSchool', () => {
  it('无缓存返回 null，保存后可读回', () => {
    expect(getGuestSchool()).toBe(null)
    saveGuestSchool('演示大学')
    expect(getGuestSchool()).toBe('演示大学')
  })
})
