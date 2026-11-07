import { describe, expect, it } from 'vitest'
import { passwordPattern, validateRegisterForm } from './registerRules'

describe('registerRules', () => {
  it('手机号必须为 11 位数字', () => {
    expect(validateRegisterForm({ phone: '138', password: 'abc12345', schoolId: 1, agreed: true }).phone)
      .toBeTruthy()
    expect(validateRegisterForm({ phone: '13812341234', password: 'abc12345', schoolId: 1, agreed: true }).phone)
      .toBeUndefined()
  })

  it('密码 8-20 位且须含字母与数字', () => {
    expect(passwordPattern.test('abcdefg1')).toBe(true)
    expect(passwordPattern.test('12345678')).toBe(false) // 纯数字
    expect(passwordPattern.test('abcdefgh')).toBe(false) // 纯字母
    expect(passwordPattern.test('abc1234')).toBe(false) // 7 位
    expect(passwordPattern.test('a1')).toBe(false) // 2 位
  })

  it('agreed 必须为 true(公约不得默认勾选,BR-004)', () => {
    const errors = validateRegisterForm({ phone: '13812341234', password: 'abc12345', schoolId: 1, agreed: false })
    expect(errors.agreed).toBeTruthy()
  })

  it('学校必须已选择', () => {
    const errors = validateRegisterForm({ phone: '13812341234', password: 'abc12345', schoolId: null, agreed: true })
    expect(errors.schoolId).toBeTruthy()
  })

  it('全部合法时无错误', () => {
    expect(validateRegisterForm({ phone: '13812341234', password: 'abc12345', schoolId: 1, agreed: true }))
      .toEqual({})
  })
})
