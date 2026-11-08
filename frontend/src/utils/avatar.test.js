import { describe, expect, it } from 'vitest'
import { avatarColor } from './avatar'

describe('utils/avatar', () => {
  it('同一种子颜色稳定，格式为 #rrggbb', () => {
    expect(avatarColor('seed-1')).toBe(avatarColor('seed-1'))
    expect(avatarColor('seed-1')).toMatch(/^#[0-9a-f]{6}$/)
  })

  it('空种子返回兜底色', () => {
    expect(avatarColor(null)).toMatch(/^#[0-9a-f]{6}$/)
  })
})
