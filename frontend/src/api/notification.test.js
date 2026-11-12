import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))

import request from '@/utils/request'
import { getNotifications, getUnreadCount, markAllNotificationsRead, markNotificationRead } from './notification'

describe('api/notification', () => {
  beforeEach(() => vi.clearAllMocks())

  it('getNotifications 游标 + 类型筛选进 params', async () => {
    await getNotifications({ cursor: 1, size: 10, type: 'like' })
    expect(request.get).toHaveBeenCalledWith('/notifications', { params: { cursor: 1, size: 10, type: 'like' } })
  })

  it('getUnreadCount 走轻量接口', async () => {
    await getUnreadCount()
    expect(request.get).toHaveBeenCalledWith('/notifications/unread-count')
  })

  it('markNotificationRead 走 PUT /notifications/{id}/read(无请求体)', async () => {
    await markNotificationRead(9)
    expect(request.put).toHaveBeenCalledWith('/notifications/9/read')
  })

  it('markAllNotificationsRead 走 PUT /notifications/read-all', async () => {
    await markAllNotificationsRead()
    expect(request.put).toHaveBeenCalledWith('/notifications/read-all')
  })
})
