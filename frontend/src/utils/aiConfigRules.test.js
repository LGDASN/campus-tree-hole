import { describe, expect, it } from 'vitest'
import { buildAiConfigPayload, countAiConfigChanges, validateAiConfig } from './aiConfigRules'

describe('utils/aiConfigRules', () => {
  it('阈值 0.1-1.0', () => {
    expect(validateAiConfig({ auditThreshold: 0.05 }).join()).toContain('阈值')
    expect(validateAiConfig({ auditThreshold: 1.1 }).join()).toContain('阈值')
    expect(validateAiConfig({ auditThreshold: 0.7 })).toEqual([])
  })

  it('识别超时 1000-10000,回复超时 1000-15000', () => {
    expect(validateAiConfig({ auditTimeoutMs: 999 }).join()).toContain('识别超时')
    expect(validateAiConfig({ auditTimeoutMs: 10001 }).join()).toContain('识别超时')
    expect(validateAiConfig({ replyTimeoutMs: 15001 }).join()).toContain('回复超时')
    expect(validateAiConfig({ auditTimeoutMs: 5000, replyTimeoutMs: 8000 })).toEqual([])
  })

  it('日限额 0-10000;模板 ≤5 条且每条 ≤100 字', () => {
    expect(validateAiConfig({ replyDailyLimit: -1 }).join()).toContain('日限额')
    expect(validateAiConfig({ replyDailyLimit: 10001 }).join()).toContain('日限额')
    expect(validateAiConfig({ fallbackTemplates: Array.from({ length: 6 }, () => 'x') }).join()).toContain('模板')
    expect(validateAiConfig({ fallbackTemplates: ['x'.repeat(101)] }).join()).toContain('100 字')
    expect(validateAiConfig({ fallbackTemplates: ['x'.repeat(100), 'y'] })).toEqual([])
  })

  it('自动处置阈值不能低于人工审核阈值', () => {
    expect(
      validateAiConfig({
        auditThreshold: 0.8,
        autoBlockEnabled: true,
        autoBlockThreshold: 0.7,
      }).join(),
    ).toContain('自动处置阈值')
    expect(
      validateAiConfig({ auditThreshold: 0.7, autoBlockEnabled: true, autoBlockThreshold: 0.9 }),
    ).toEqual([])
    // 自动处置关闭时不拦（阈值只是保留值）
    expect(
      validateAiConfig({ auditThreshold: 0.8, autoBlockEnabled: false, autoBlockThreshold: 0.7 }),
    ).toEqual([])
  })

  it('部分更新:只提交与初始快照不同的字段', () => {
    const initial = {
      auditEnabled: true,
      auditThreshold: 0.7,
      autoBlockEnabled: true,
      autoBlockThreshold: 0.9,
      fallbackTemplates: ['a'],
    }
    const form = {
      auditEnabled: false,
      auditThreshold: 0.7,
      autoBlockEnabled: true,
      autoBlockThreshold: 0.95,
      fallbackTemplates: ['a'],
    }
    expect(buildAiConfigPayload(form, initial)).toEqual({ auditEnabled: false, autoBlockThreshold: 0.95 })
    expect(countAiConfigChanges(form, initial)).toBe(2)
    expect(countAiConfigChanges(initial, initial)).toBe(0)
  })
})
