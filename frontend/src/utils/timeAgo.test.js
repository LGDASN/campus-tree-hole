import { describe, expect, it } from 'vitest'
import { timeAgo, ttlLabel } from './timeAgo'

const NOW = new Date('2026-11-08T12:00:00').getTime()

describe('utils/timeAgo', () => {
  it('1 分钟内为「刚刚」，分钟/小时/天逐级', () => {
    expect(timeAgo('2026-11-08T11:59:30', NOW)).toBe('刚刚')
    expect(timeAgo('2026-11-08T11:57:00', NOW)).toBe('3 分钟前')
    expect(timeAgo('2026-11-08T09:00:00', NOW)).toBe('3 小时前')
    expect(timeAgo('2026-11-06T12:00:00', NOW)).toBe('2 天前')
  })

  it('超 7 天显示日期，非法输入返回空串', () => {
    expect(timeAgo('2026-10-01T12:00:00', NOW)).toBe('2026-10-01')
    expect(timeAgo(null, NOW)).toBe('')
    expect(timeAgo('bad', NOW)).toBe('')
  })

  it('ttlLabel：null 为永久保留，按小时，过期已销毁', () => {
    expect(ttlLabel(null, NOW)).toBe('永久保留')
    expect(ttlLabel('2026-11-08T18:00:00', NOW)).toBe('6 小时后销毁')
    expect(ttlLabel('2026-11-08T12:30:00', NOW)).toBe('1 小时内销毁')
    expect(ttlLabel('2026-11-08T10:00:00', NOW)).toBe('已销毁')
  })
})
