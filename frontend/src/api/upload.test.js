import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))

import request from '@/utils/request'
import { uploadImage } from './upload'

describe('api/upload', () => {
  beforeEach(() => vi.clearAllMocks())

  it('以 multipart 携带 file 字段上传', async () => {
    const file = new File(['abc'], 'a.jpg', { type: 'image/jpeg' })
    await uploadImage(file)
    expect(request.post).toHaveBeenCalledTimes(1)
    const [url, body] = request.post.mock.calls[0]
    expect(url).toBe('/upload/image')
    expect(body).toBeInstanceOf(FormData)
    expect(body.get('file')).toBe(file)
  })
})
