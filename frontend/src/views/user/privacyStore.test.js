import { describe, expect, it } from 'vitest'
import { DEFAULTS, buildPrivacyPayload, prefsFromMe } from './privacyStore'

describe('privacyStore', () => {
  it('payload 只含三项开关，绝不含 auditNotify(后端恒 true,不提交)', () => {
    const payload = buildPrivacyPayload({ likeNotify: false, favoriteNotify: true, commentNotify: true })
    expect(payload).toEqual({ likeNotify: false, favoriteNotify: true, commentNotify: true })
    expect('auditNotify' in payload).toBe(false)
  })

  it('prefsFromMe 用 /user/me 的真实值（不再读 localStorage 镜像）', () => {
    expect(prefsFromMe({ likeNotify: false, favoriteNotify: true, commentNotify: false }))
      .toEqual({ likeNotify: false, favoriteNotify: true, commentNotify: false })
  })

  it('后端缺字段 / 返回 null 时回退默认全开', () => {
    expect(prefsFromMe({})).toEqual(DEFAULTS)
    expect(prefsFromMe({ likeNotify: null, favoriteNotify: null, commentNotify: null })).toEqual(DEFAULTS)
    expect(prefsFromMe(null)).toEqual(DEFAULTS)
  })

  it('prefsFromMe 不把 auditNotify 带进结果（审核通知恒开，无该列）', () => {
    expect('auditNotify' in prefsFromMe({ auditNotify: false })).toBe(false)
  })
})
