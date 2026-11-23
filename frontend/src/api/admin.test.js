import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))

import request from '@/utils/request'
import {
  exportOperationLogs,
  getAdminUsers,
  getOperationLogActions,
  getOperationLogs,
  getParams,
  resetParams,
  updateParams,
  updateUserStatus,
} from './admin'

describe('api/admin', () => {
  beforeEach(() => vi.clearAllMocks())

  it('getOperationLogs 普通分页 + 筛选参数进 params', async () => {
    await getOperationLogs({ action: 'BLOCK_POST', page: 1, size: 20 })
    expect(request.get).toHaveBeenCalledWith('/admin/operation-logs', { params: { action: 'BLOCK_POST', page: 1, size: 20 } })
  })

  it('getAdminUsers 分页 + 精确手机号/状态筛选', async () => {
    await getAdminUsers({ page: 1, size: 20, phone: '13900001111', status: 'muted' })
    expect(request.get).toHaveBeenCalledWith('/admin/users', { params: { page: 1, size: 20, phone: '13900001111', status: 'muted' } })
  })

  it('updateUserStatus 走 PUT /admin/users/{id}/status', async () => {
    await updateUserStatus(5, { status: 'muted', banDays: 7, reason: 'x' })
    expect(request.put).toHaveBeenCalledWith('/admin/users/5/status', { status: 'muted', banDays: 7, reason: 'x' })
  })

  it('getParams 走 GET /admin/params', async () => {
    await getParams()
    expect(request.get).toHaveBeenCalledWith('/admin/params')
  })

  it('updateParams 走 PUT /admin/params(部分更新)', async () => {
    await updateParams({ defaultTtl: 604800 })
    expect(request.put).toHaveBeenCalledWith('/admin/params', { defaultTtl: 604800 })
  })

  it('resetParams 走 POST /admin/params/reset', async () => {
    await resetParams()
    expect(request.post).toHaveBeenCalledWith('/admin/params/reset')
  })

  it('getOperationLogActions 走 GET /admin/operation-logs/actions', async () => {
    await getOperationLogActions()
    expect(request.get).toHaveBeenCalledWith('/admin/operation-logs/actions')
  })

  it('exportOperationLogs 携带与列表一致的筛选参数', async () => {
    const params = { action: 'EDIT_PARAM', startTime: '2026-11-01T00:00:00.000Z' }
    await exportOperationLogs(params)
    expect(request.get).toHaveBeenCalledWith('/admin/operation-logs/export', { params })
  })
})
