import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))

import request from '@/utils/request'
import { createWord, deleteWord, getWords, testWord, updateWord } from './word'

describe('api/word', () => {
  beforeEach(() => vi.clearAllMocks())

  it('getWords 普通分页参数(page/size)进 params', async () => {
    await getWords({ page: 1, size: 20, category: 'abuse' })
    expect(request.get).toHaveBeenCalledWith('/words', { params: { page: 1, size: 20, category: 'abuse' } })
  })

  it('createWord 携带完整词条体', async () => {
    const data = { word: 'x', matchType: 'contains', category: 'ad', action: 'replace' }
    await createWord(data)
    expect(request.post).toHaveBeenCalledWith('/words', data)
  })

  it('updateWord 走 PUT /words/{id}(部分更新)', async () => {
    await updateWord(5, { action: 'log' })
    expect(request.put).toHaveBeenCalledWith('/words/5', { action: 'log' })
  })

  it('deleteWord 走 DELETE /words/{id}', async () => {
    await deleteWord(5)
    expect(request.delete).toHaveBeenCalledWith('/words/5')
  })

  it('testWord 走 POST /words/test 且只带 text', async () => {
    await testWord('测试文本')
    expect(request.post).toHaveBeenCalledWith('/words/test', { text: '测试文本' })
  })
})
