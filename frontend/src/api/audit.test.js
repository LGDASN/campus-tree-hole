import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))

import request from '@/utils/request'
import { getAuditReasons, getAuditTaskDetail, getAuditTasks, handleAuditTask } from './audit'

describe('api/audit', () => {
  beforeEach(() => vi.clearAllMocks())

  it('getAuditTasks 走 GET /audit/tasks 且筛选参数进 params(游标分页)', async () => {
    await getAuditTasks({ status: 'pending', cursor: 1, size: 10 })
    expect(request.get).toHaveBeenCalledWith('/audit/tasks', { params: { status: 'pending', cursor: 1, size: 10 } })
  })

  it('getAuditTaskDetail 路径含 id', async () => {
    await getAuditTaskDetail(501)
    expect(request.get).toHaveBeenCalledWith('/audit/tasks/501')
  })

  it('handleAuditTask 走 POST 且携带处置体', async () => {
    const data = { result: 'block', reasonCode: 'abuse', reasonDetail: 'x' }
    await handleAuditTask(501, data)
    expect(request.post).toHaveBeenCalledWith('/audit/tasks/501/handle', data)
  })

  it('getAuditReasons 走 GET /audit/reasons', async () => {
    await getAuditReasons()
    expect(request.get).toHaveBeenCalledWith('/audit/reasons')
  })
})
