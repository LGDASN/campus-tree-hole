import { describe, expect, it } from 'vitest'
import { assetUrl } from './assetUrl'

describe('utils/assetUrl', () => {
  it('上传相对路径拼上 baseURL(后端 context-path=/api/v1,静态资源挂在 context 下)', () => {
    expect(assetUrl('/uploads/2026/11/abc.png')).toBe('/api/v1/uploads/2026/11/abc.png')
  })

  it('data URI 与完整 http 地址原样返回', () => {
    expect(assetUrl('data:image/svg+xml;utf8,xxx')).toBe('data:image/svg+xml;utf8,xxx')
    expect(assetUrl('https://example.com/a.png')).toBe('https://example.com/a.png')
  })

  it('空值返回空串不抛异常', () => {
    expect(assetUrl(null)).toBe('')
    expect(assetUrl('')).toBe('')
  })
})
