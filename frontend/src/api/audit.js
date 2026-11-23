import request from '@/utils/request'

// 审核后台(接口文档 3.8):出参只含 anonymousIdentityId + displayName,绝无 userId(审核端零身份泄露)
export function getAuditTasks(params) {
  return request.get('/audit/tasks', { params })
}

export function getAuditTaskDetail(id) {
  return request.get(`/audit/tasks/${id}`)
}

export function handleAuditTask(id, data) {
  return request.post(`/audit/tasks/${id}/handle`, data)
}

export function getAuditReasons() {
  return request.get('/audit/reasons')
}

// ⭐ 审核视角取帖子(3.8.5):任意状态可读,不受"仅作者可见"限制;出参无 userId
export function getAuditPost(id) {
  return request.get(`/audit/posts/${id}`)
}

// ⭐ 不经任务直接处置(3.8.6):请求体与 3.8.3 相同
export function disposeAuditPost(id, data) {
  return request.post(`/audit/posts/${id}/disposition`, data)
}
