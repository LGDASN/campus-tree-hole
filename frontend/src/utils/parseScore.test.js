import { describe, expect, it } from 'vitest'
import { parseScore } from './parseScore'

describe('utils/parseScore', () => {
  it('空输入返回 undefined(不过滤)', () => {
    expect(parseScore('')).toBeUndefined()
    expect(parseScore('   ')).toBeUndefined()
    expect(parseScore(null)).toBeUndefined()
    expect(parseScore(undefined)).toBeUndefined()
  })
  it('合法值与边界返回 number', () => {
    expect(parseScore('0')).toBe(0)
    expect(parseScore('1')).toBe(1)
    expect(parseScore('0.5')).toBe(0.5)
    expect(parseScore('1e-2')).toBeCloseTo(0.01)
  })
  it('非数字返回 null', () => {
    expect(parseScore('abc')).toBeNull()
    expect(parseScore('0.5x')).toBeNull()
    expect(parseScore('NaN')).toBeNull()
    expect(parseScore('Infinity')).toBeNull()
  })
  it('越界返回 null', () => {
    expect(parseScore('-0.1')).toBeNull()
    expect(parseScore('1.5')).toBeNull()
  })
})
