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

export function getMyFavorites(params) {
  return request.get('/user/favorites', { params })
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
