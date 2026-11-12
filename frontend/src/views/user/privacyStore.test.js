import { beforeEach, describe, expect, it } from 'vitest'
import { buildPrivacyPayload, loadPrivacyPrefs, savePrivacyPrefs } from './privacyStore'

const ls = new Map()
beforeEach(() => {
  ls.clear()
  globalThis.localStorage = {
    getItem: (k) => (ls.has(k) ? ls.get(k) : null),
    setItem: (k, v) => ls.set(k, String(v)),
    removeItem: (k) => ls.delete(k),
  }
})

describe('privacyStore', () => {
  it('payload 只含三项开关，绝不含 auditNotify(后端恒 true,不提交也不镜像)', () => {
    const payload = buildPrivacyPayload({ likeNotify: false, favoriteNotify: true, commentNotify: true })
    expect(payload).toEqual({ likeNotify: false, favoriteNotify: true, commentNotify: true })
    expect('auditNotify' in payload).toBe(false)
  })

  it('无镜像时默认三项全 true', () => {
    expect(loadPrivacyPrefs()).toEqual({ likeNotify: true, favoriteNotify: true, commentNotify: true })
  })

  it('镜像往返一致', () => {
    const prefs = { likeNotify: false, favoriteNotify: true, commentNotify: false }
    savePrivacyPrefs(prefs)
    expect(loadPrivacyPrefs()).toEqual(prefs)
  })

  it('镜像数据损坏时回退默认值', () => {
    ls.set('treehole_privacy', '{broken json')
    expect(loadPrivacyPrefs()).toEqual({ likeNotify: true, favoriteNotify: true, commentNotify: true })
  })
})
