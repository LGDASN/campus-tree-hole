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
