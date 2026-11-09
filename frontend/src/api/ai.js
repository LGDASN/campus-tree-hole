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
