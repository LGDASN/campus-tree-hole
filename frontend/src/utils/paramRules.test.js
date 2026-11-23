import { describe, expect, it } from 'vitest'
import { buildParamsPayload, validateLimit, validateParams } from './paramRules'

describe('utils/paramRules', () => {
  it('validateLimit:1-1000(0 与负数与超大值拒绝)', () => {
    expect(validateLimit(0).length).toBe(1)
    expect(validateLimit(-1).length).toBe(1)
    expect(validateLimit(1001).length).toBe(1)
    expect(validateLimit(1)).toEqual([])
    expect(validateLimit(1000)).toEqual([])
    expect(validateLimit(null)).toEqual([]) // 未填 = 不校验
  })

  it('validateParams:defaultTtl 须在 ttlOptions 内,ttlOptions 须含 0', () => {
    expect(validateParams({ ttlOptions: [3600, 0], defaultTtl: 86400 }).join()).toContain('默认')
    expect(validateParams({ ttlOptions: [3600], defaultTtl: 3600 }).join()).toContain('永久')
    expect(validateParams({ ttlOptions: [3600, 0], defaultTtl: 3600 })).toEqual([])
    expect(validateParams({ ttlOptions: [3600, 3600, 0], defaultTtl: 3600 }).join()).toContain('重复')
    expect(validateParams({ ttlOptions: [1, 2, 3, 4, 5, 0], defaultTtl: 1 }).join()).toContain('最多')
  })

  it('buildParamsPayload 只提交与初始快照不同的字段(部分更新语义)', () => {
    const initial = { defaultTtl: 86400, postRateLimit: { perHour: 10, perDay: 30 }, commentRateLimit: { perHour: 30 } }
    const form = { defaultTtl: 604800, postRateLimit: { perHour: 10, perDay: 30 }, commentRateLimit: { perHour: 30 } }
    expect(buildParamsPayload(form, initial)).toEqual({ defaultTtl: 604800 })
    const form2 = { ...initial, commentRateLimit: { perHour: 50 } }
    expect(buildParamsPayload(form2, initial)).toEqual({ commentRateLimit: { perHour: 50 } })
    expect(buildParamsPayload({ ...initial }, initial)).toEqual({})
  })
})
