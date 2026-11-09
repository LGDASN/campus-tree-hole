import request from '@/utils/request'

// 管理端其他(接口文档 3.11):本阶段仅操作日志(3.11.3);用户列表/禁言、参数配置阶段五补
export function getOperationLogs(params) {
  return request.get('/admin/operation-logs', { params })
}
