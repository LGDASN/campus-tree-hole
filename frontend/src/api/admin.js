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

// 恢复默认参数：后端从「启动时的 yml 快照」恢复，不是前端写死一份默认值
export function resetParams() {
  return request.post('/admin/params/reset')
}

// —— 操作日志（3.11.3，只读）——
// 操作类型筛选项由后端按真实数据聚合，避免新增操作类型后筛不到
export function getOperationLogActions() {
  return request.get('/admin/operation-logs/actions')
}

// 导出：后端按当前筛选条件生成 CSV（UTF-8 BOM），返回 {fileName, content, total, truncated}
export function exportOperationLogs(params) {
  return request.get('/admin/operation-logs/export', { params })
}

// ⭐ 话题管理（3.11.x）：运营可控 —— 新增 / 改名 / 排序 / 隐藏 / 删除
// 删除会被后端校验：该话题下仍有帖子时返回 10001，提示改为隐藏
export function getAdminTopics() {
  return request.get('/admin/topics')
}

export function createAdminTopic(data) {
  return request.post('/admin/topics', data)
}

export function updateAdminTopic(id, data) {
  return request.put(`/admin/topics/${id}`, data)
}

export function deleteAdminTopic(id) {
  return request.delete(`/admin/topics/${id}`)
}