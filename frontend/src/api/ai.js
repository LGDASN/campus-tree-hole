import request from '@/utils/request'

// AI 能力(接口文档 3.10):识别结果零 userId;配置绝不回显 apiKey
export function getAiLabels(params) {
  return request.get('/ai/labels', { params })
}

export function markAiFalsePositive(id, falsePositive) {
  return request.put(`/ai/labels/${id}/false-positive`, { falsePositive })
}

export function getAiConfig() {
  return request.get('/ai/config')
}

export function updateAiConfig(data) {
  return request.put('/ai/config', data)
}

// —— 管理端扩展能力（均为真实执行，不是演示占位） ——
// 恢复默认：后端从「启动时的配置快照」恢复，不是前端写死一份默认值
export function resetAiConfig() {
  return request.post('/ai/config/reset')
}

// 运行统计：按 ai_label / ai_reply 实时聚合
export function getAiConfigStats() {
  return request.get('/ai/config/stats')
}

// 连通性自检：真实发起一次极小的模型调用
export function testAiConnection() {
  return request.post('/ai/config/test')
}

// 内容识别试跑：用当前配置识别一段文本，不产生任何处置
export function testAiAudit(text) {
  return request.post('/ai/test-audit', { text })
}
