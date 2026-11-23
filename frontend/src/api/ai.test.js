import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))

import request from '@/utils/request'
import {
  getAiConfig,
  getAiConfigStats,
  getAiLabels,
  markAiFalsePositive,
  resetAiConfig,
  testAiAudit,
  testAiConnection,
  updateAiConfig,
} from './ai'

describe('api/ai', () => {
  beforeEach(() => vi.clearAllMocks())

  it('getAiLabels 游标 + 分数区间进 params', async () => {
    await getAiLabels({ minScore: 0.5, cursor: 1, size: 20 })
    expect(request.get).toHaveBeenCalledWith('/ai/labels', { params: { minScore: 0.5, cursor: 1, size: 20 } })
  })

  it('markAiFalsePositive 走 PUT 且携带布尔体', async () => {
    await markAiFalsePositive(7, true)
    expect(request.put).toHaveBeenCalledWith('/ai/labels/7/false-positive', { falsePositive: true })
  })

  it('getAiConfig 走 GET /ai/config', async () => {
    await getAiConfig()
    expect(request.get).toHaveBeenCalledWith('/ai/config')
  })

  it('updateAiConfig 走 PUT /ai/config', async () => {
    await updateAiConfig({ auditEnabled: false, auditThreshold: 0.8 })
    expect(request.put).toHaveBeenCalledWith('/ai/config', { auditEnabled: false, auditThreshold: 0.8 })
  })

  it('resetAiConfig 走 POST /ai/config/reset', async () => {
    await resetAiConfig()
    expect(request.post).toHaveBeenCalledWith('/ai/config/reset')
  })

  it('getAiConfigStats 走 GET /ai/config/stats', async () => {
    await getAiConfigStats()
    expect(request.get).toHaveBeenCalledWith('/ai/config/stats')
  })

  it('testAiConnection 走 POST /ai/config/test', async () => {
    await testAiConnection()
    expect(request.post).toHaveBeenCalledWith('/ai/config/test')
  })

  it('testAiAudit 把文本放进请求体', async () => {
    await testAiAudit('一段待检文本')
    expect(request.post).toHaveBeenCalledWith('/ai/test-audit', { text: '一段待检文本' })
  })
})
