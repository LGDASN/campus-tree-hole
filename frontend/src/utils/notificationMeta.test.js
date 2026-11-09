import { describe, expect, it } from 'vitest'
import { NOTIFICATION_TABS, typeLabelOf } from './notificationMeta'

describe('utils/notificationMeta', () => {
  it('类型标签齐全', () => {
    expect(typeLabelOf('comment')).toBe('评论')
    expect(typeLabelOf('like')).toBe('点赞')
    expect(typeLabelOf('audit')).toBe('审核结果')
    expect(typeLabelOf('unknown')).toBe('系统')
  })

  it('Tab 分组:互动含 comment/reply,点赞含 like/favorite,审核含 audit/report', () => {
    expect(NOTIFICATION_TABS.map((t) => t.value)).toEqual(['', 'interact', 'like', 'audit'])
    expect(NOTIFICATION_TABS[1].matches).toEqual(['comment', 'reply'])
    expect(NOTIFICATION_TABS[2].matches).toEqual(['like', 'favorite'])
    expect(NOTIFICATION_TABS[3].matches).toEqual(['audit', 'report'])
  })
})
