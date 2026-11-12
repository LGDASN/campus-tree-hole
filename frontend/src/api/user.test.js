import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))

import request from '@/utils/request'
import { getMe, updatePrivacy, changePassword, getMyPosts, getMyComments, getMyFavorites, getAnonymousIdentity, regenerateIdentity } from './user'

describe('api/user', () => {
  beforeEach(() => vi.clearAllMocks())

  it('getMe 请求当前用户信息', async () => {
    await getMe()
    expect(request.get).toHaveBeenCalledWith('/user/me')
  })

  it('updatePrivacy 走 PUT /user/privacy', async () => {
    await updatePrivacy({ likeNotify: false })
    expect(request.put).toHaveBeenCalledWith('/user/privacy', { likeNotify: false })
  })

  it('changePassword 走 PUT /user/password', async () => {
    await changePassword({ oldPassword: 'a1234567', newPassword: 'b7654321' })
    expect(request.put).toHaveBeenCalledWith('/user/password', { oldPassword: 'a1234567', newPassword: 'b7654321' })
  })

  it('getMyPosts 走 GET /user/posts 且参数进 params', async () => {
    await getMyPosts({ cursor: 1, size: 10 })
    expect(request.get).toHaveBeenCalledWith('/user/posts', { params: { cursor: 1, size: 10 } })
  })

  it('getMyComments 走 GET /user/comments 参数进 params', async () => {
    await getMyComments({ cursor: 1, size: 10 })
    expect(request.get).toHaveBeenCalledWith('/user/comments', { params: { cursor: 1, size: 10 } })
  })

  it('getMyFavorites 走 GET /user/favorites', async () => {
    await getMyFavorites({ cursor: 1 })
    expect(request.get).toHaveBeenCalledWith('/user/favorites', { params: { cursor: 1 } })
  })

  it('getAnonymousIdentity 参数进 params', async () => {
    await getAnonymousIdentity({ postId: 3 })
    expect(request.get).toHaveBeenCalledWith('/anonymous/identity', { params: { postId: 3 } })
  })

  it('regenerateIdentity 走 POST 且带 exclude', async () => {
    await regenerateIdentity({ exclude: '今晚的橘猫' })
    expect(request.post).toHaveBeenCalledWith('/anonymous/identity/regenerate', { exclude: '今晚的橘猫' })
  })
})
