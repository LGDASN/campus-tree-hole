import { describe, expect, it } from 'vitest'
import { isPostGone } from './postStatus'

describe('utils/postStatus', () => {
  it('destroyed/deleted 视为已失效(我的评论置灰)', () => {
    expect(isPostGone('destroyed')).toBe(true)
    expect(isPostGone('deleted')).toBe(true)
    expect(isPostGone('published')).toBe(false)
    expect(isPostGone('blocked')).toBe(false)
    expect(isPostGone(null)).toBe(false)
  })
})
