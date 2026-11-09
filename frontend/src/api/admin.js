import request from '@/utils/request'

// 管理端其他(接口文档 3.11):本阶段仅操作日志(3.11.3);用户列表/禁言、参数配置阶段五补
export function getOperationLogs(params) {
  return request.get('/admin/operation-logs', { params })
}

// 用户管理(3.11.1/3.11.2):手机号后端已脱敏;phone 精确匹配
export function getAdminUsers(params) {
  return request.get('/admin/users', { params })
}

export function updateUserStatus(id, data) {
  return request.put(`/admin/users/${id}/status`, data)
}

// 参数配置(3.11.4/3.11.5)
export function getParams() {
  return request.get('/admin/params')
}

export function updateParams(data) {
  return request.put('/admin/params', data)
}
