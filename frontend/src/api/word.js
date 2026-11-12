import request from '@/utils/request'

// 敏感词管理(接口文档 3.9):普通分页(page/size),写操作返回 reloaded(热更新结果)
export function getWords(params) {
  return request.get('/words', { params })
}

export function createWord(data) {
  return request.post('/words', data)
}

export function updateWord(id, data) {
  return request.put(`/words/${id}`, data)
}

export function deleteWord(id) {
  return request.delete(`/words/${id}`)
}

export function testWord(text) {
  return request.post('/words/test', { text })
}
