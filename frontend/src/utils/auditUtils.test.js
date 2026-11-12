import { describe, expect, it } from 'vitest'
import { buildHandleRequest, isDeadlinePassed, priorityMeta } from './auditUtils'

const NOW = new Date('2026-11-09T12:00:00').getTime()

describe('utils/auditUtils', () => {
  it('priorityMeta 四档标签齐全', () => {
    expect(priorityMeta('urgent').label).toBe('紧急')
    expect(priorityMeta('high').label).toBe('高')
    expect(priorityMeta('medium').label).toBe('中')
    expect(priorityMeta('low').label).toBe('低')
    expect(priorityMeta('unknown').label).toBe('未知')
  })

  it('isDeadlinePassed 按时间正确判断(ISO 解析,不比较字符串)', () => {
    expect(isDeadlinePassed('2026-11-09T11:59:00', NOW)).toBe(true)
    expect(isDeadlinePassed('2026-11-09T12:01:00', NOW)).toBe(false)
    expect(isDeadlinePassed(null, NOW)).toBe(false)
    expect(isDeadlinePassed('bad', NOW)).toBe(false)
  })

  it('buildHandleRequest:ban 才带 banDays,其余不带', () => {
    expect(buildHandleRequest({ result: 'ban', reasonCode: 'abuse', reasonDetail: '', banDays: 7 }))
      .toEqual({ result: 'ban', reasonCode: 'abuse', reasonDetail: '', banDays: 7 })
    expect(buildHandleRequest({ result: 'ban', reasonCode: 'abuse', reasonDetail: '', banDays: 0 }))
      .toEqual({ result: 'ban', reasonCode: 'abuse', reasonDetail: '', banDays: 0 }) // 0=永久,仍须携带
    expect(buildHandleRequest({ result: 'block', reasonCode: 'abuse', reasonDetail: 'x', banDays: null }))
      .toEqual({ result: 'block', reasonCode: 'abuse', reasonDetail: 'x' }) // 无 banDays 键
    expect(buildHandleRequest({ result: 'pass', reasonCode: 'other', reasonDetail: '' }))
      .toEqual({ result: 'pass', reasonCode: 'other', reasonDetail: '' })
  })
})
