import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))

import request from '@/utils/request'
import { getOperationLogs } from './admin'

describe('api/admin', () => {
  beforeEach(() => vi.clearAllMocks())

  it('getOperationLogs 普通分页 + 筛选参数进 params', async () => {
    await getOperationLogs({ action: 'BLOCK_POST', page: 1, size: 20 })
    expect(request.get).toHaveBeenCalledWith('/admin/operation-logs', { params: { action: 'BLOCK_POST', page: 1, size: 20 } })
  })
})
