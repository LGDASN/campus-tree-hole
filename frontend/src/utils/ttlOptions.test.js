import { describe, expect, it } from 'vitest'
import { DEFAULT_TTL, TTL_OPTIONS, ttlLabelOf, ttlNeedsConfirm } from './ttlOptions'

describe('utils/ttlOptions', () => {
  it('五档取值与契约一致(秒)', () => {
    expect(TTL_OPTIONS.map((o) => o.value)).toEqual([3600, 21600, 86400, 604800, 0])
  })

  it('≤24h 需二次确认(BR-013)，7 天与永久不需要', () => {
    expect(ttlNeedsConfirm(3600)).toBe(true)
    expect(ttlNeedsConfirm(86400)).toBe(true)
    expect(ttlNeedsConfirm(604800)).toBe(false)
    expect(ttlNeedsConfirm(0)).toBe(false)
  })

  it('label 映射与默认值', () => {
    expect(ttlLabelOf(86400)).toBe('24 小时')
    expect(DEFAULT_TTL).toBe(86400)
  })
})
