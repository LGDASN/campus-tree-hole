import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))

import request from '@/utils/request'
import { getPublicConfig } from './config'

describe('api/config', () => {
  beforeEach(() => vi.clearAllMocks())

  it('公开配置走 GET /config/public(无需登录)', async () => {
    await getPublicConfig()
    expect(request.get).toHaveBeenCalledWith('/config/public')
  })
})
