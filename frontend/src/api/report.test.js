import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))

import request from '@/utils/request'
import { getMyReports, getReportReasons, submitReport } from './report'

describe('api/report', () => {
  beforeEach(() => vi.clearAllMocks())

  it('getReportReasons 走 GET /reports/reasons', async () => {
    await getReportReasons()
    expect(request.get).toHaveBeenCalledWith('/reports/reasons')
  })

  it('submitReport 携带完整举报体', async () => {
    const data = { targetType: 'post', targetId: 1, reasonCode: 'bullying', reasonDetail: 'x', evidenceUrls: ['/uploads/a.jpg'] }
    await submitReport(data)
    expect(request.post).toHaveBeenCalledWith('/reports', data)
  })

  it('getMyReports 游标 + 状态筛选进 params', async () => {
    await getMyReports({ cursor: 1, size: 10, status: 'pending' })
    expect(request.get).toHaveBeenCalledWith('/reports/mine', { params: { cursor: 1, size: 10, status: 'pending' } })
  })
})
