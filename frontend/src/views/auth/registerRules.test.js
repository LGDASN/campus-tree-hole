import { describe, expect, it } from 'vitest'
import { passwordPattern, phonePattern, validateRegisterForm } from './registerRules'

describe('registerRules', () => {
  it('手机号必须为 11 位数字', () => {
    expect(validateRegisterForm({ phone: '138', password: 'abc12345', schoolId: 1, agreed: true }).phone)
      .toBeTruthy()
    expect(validateRegisterForm({ phone: '13812341234', password: 'abc12345', schoolId: 1, agreed: true }).phone)
      .toBeUndefined()
  })

  it('手机号号段与后端一致（1[3-9] 开头，12x 号段拒绝）', () => {
    expect(phonePattern.test('13812341234')).toBe(true)
    expect(phonePattern.test('19912341234')).toBe(true)
    expect(phonePattern.test('12812341234')).toBe(false) // 12x 号段：后端会拒，前端也应拒
    expect(phonePattern.test('1381234123')).toBe(false) // 10 位
    expect(phonePattern.test('138123412345')).toBe(false) // 12 位
  })

  it('密码 8-20 位且须含字母与数字', () => {
    expect(passwordPattern.test('abcdefg1')).toBe(true)
    expect(passwordPattern.test('12345678')).toBe(false) // 纯数字
    expect(passwordPattern.test('abcdefgh')).toBe(false) // 纯字母
    expect(passwordPattern.test('abc1234')).toBe(false) // 7 位
    expect(passwordPattern.test('a1')).toBe(false) // 2 位
    expect(passwordPattern.test('a1'.repeat(11))).toBe(false) // 22 位（超过 20）
  })

  it('密码允许符号（与后端 \\S{8,20} 一致，不得比后端严）', () => {
    expect(passwordPattern.test('abc12345!')).toBe(true)
    expect(passwordPattern.test('a1@#$%^&*')).toBe(true)
    // 含空格仍拒绝：后端 \\S 不允许空白
    expect(passwordPattern.test('abc 12345')).toBe(false)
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
