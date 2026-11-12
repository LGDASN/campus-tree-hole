import { describe, expect, it } from 'vitest'
import { typeLabelOf } from './notificationMeta'

describe('utils/notificationMeta', () => {
  it('类型标签齐全', () => {
    expect(typeLabelOf('comment')).toBe('评论')
    expect(typeLabelOf('like')).toBe('点赞')
    expect(typeLabelOf('audit')).toBe('审核结果')
    expect(typeLabelOf('unknown')).toBe('系统')
  })
})
