import request from '@/utils/request'

// 注册（接口文档 3.1.1）：手机号 + 密码 + 学校 + agreed=true，注册即登录返回 token
export function register(data) {
  return request.post('/auth/register', data)
}

// 登录（接口文档 3.1.2）：返回 { token, userId, role, school, status }
export function login(data) {
  return request.post('/auth/login', data)
}

// 退出登录（接口文档 3.1.3）：无请求体，token 从 Authorization 头读取
export function logout() {
  return request.post('/auth/logout')
}
