import { describe, expect, it } from 'vitest'
import { validateImageFile } from './imageRules'

const file = (name, type, size = 1024) => ({ name, type, size })

describe('imageRules', () => {
  it('jpeg/png/gif 通过', () => {
    for (const type of ['image/jpeg', 'image/png', 'image/gif']) {
      expect(validateImageFile(file('a.jpg', type)).valid).toBe(true)
    }
  })

  it('WebP 被明确拒绝并告知用户', () => {
    const r = validateImageFile(file('a.webp', 'image/webp'))
    expect(r.valid).toBe(false)
    expect(r.message).toContain('WebP')
  })

  it('超过 10MB 被拒绝', () => {
    const r = validateImageFile(file('a.jpg', 'image/jpeg', 10 * 1024 * 1024 + 1))
    expect(r.valid).toBe(false)
    expect(r.message).toContain('10MB')
  })

  it('未知类型被拒绝', () => {
    expect(validateImageFile(file('a.txt', 'text/plain')).valid).toBe(false)
  })
})
