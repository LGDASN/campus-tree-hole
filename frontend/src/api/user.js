import request from '@/utils/request'

// 用户中心（接口文档 3.1.4 / 3.1.5 / 3.1.6 / 3.1.9）与匿名身份（3.3.1 / 3.3.2）
export function getMe() {
  return request.get('/user/me')
}

export function changePassword(data) {
  return request.put('/user/password', data)
}

export function getMyPosts(params) {
  return request.get('/user/posts', { params })
}

export function getMyComments(params) {
  return request.get('/user/comments', { params })
}

// ⭐ 我点赞的帖子(3.1.11):与收藏共用后端实现
export function getUserLiked(params) {
  return request.get('/user/liked', { params })
}

export function getMyFavorites(params) {
  return request.get('/user/favorites', { params })
}

// ⭐ 常逛的帖子(契约 3.1.10):浏览记录由详情页服务端写入,这里只读
// 后端已过滤屏蔽/待审/已销毁内容,前端无需再判断
export function getRecentPosts(params) {
  return request.get('/user/recent-posts', { params })
}

export function updatePrivacy(data) {
  return request.put('/user/privacy', data)
}

export function getAnonymousIdentity(params) {
  return request.get('/anonymous/identity', { params })
}

export function regenerateIdentity(data) {
  return request.post('/anonymous/identity/regenerate', data)
}
