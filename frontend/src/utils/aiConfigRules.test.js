import { describe, expect, it } from 'vitest'
import { validateAiConfig } from './aiConfigRules'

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
})
