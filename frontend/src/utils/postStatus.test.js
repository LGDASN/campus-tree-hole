import { describe, expect, it } from 'vitest'
import { goneReasonText, isPostGone } from './postStatus'

describe('utils/postStatus', () => {
  it('只有 published 可跳转；其余状态（含 blocked/pending）一律置灰', () => {
    expect(isPostGone('published')).toBe(false)

    // ⭐ 这三个是重点：点进去只会拿到 20002，必须不可点
    expect(isPostGone('blocked')).toBe(true)
    expect(isPostGone('pending')).toBe(true)
    expect(isPostGone('destroyed')).toBe(true)

    expect(isPostGone('deleted')).toBe(true)
    expect(isPostGone(undefined)).toBe(true)
    expect(isPostGone(null)).toBe(true) // 帖子被删除 → 后端 post 为 null
  })

  it('不可见的原因文案按状态区分（不能一律说"已销毁"）', () => {
    expect(goneReasonText('blocked')).toContain('屏蔽')
    expect(goneReasonText('pending')).toContain('审核')
    expect(goneReasonText('destroyed')).toContain('删除')
    expect(goneReasonText(null)).toContain('删除')
  })
})
