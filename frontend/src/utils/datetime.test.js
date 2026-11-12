import { describe, expect, it } from 'vitest'
import { formatDateTime } from './datetime'

describe('utils/datetime', () => {
  it('ISO 时间格式化为 YYYY-MM-DD HH:mm', () => {
    expect(formatDateTime('2026-11-20T14:30:00')).toBe('2026-11-20 14:30')
  })

  it('非法输入返回空串而非抛异常', () => {
    expect(formatDateTime(null)).toBe('')
    expect(formatDateTime('not-a-date')).toBe('')
  })
})
