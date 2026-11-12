import { describe, expect, it } from 'vitest'
import { validateWordForm } from './wordRules'

describe('utils/wordRules', () => {
  it('word 必填且 ≤128', () => {
    expect(validateWordForm({ word: '', matchType: 'contains', category: 'ad', action: 'log' }).word).toBeTruthy()
    expect(validateWordForm({ word: 'x'.repeat(129), matchType: 'contains', category: 'ad', action: 'log' }).word).toBeTruthy()
    expect(validateWordForm({ word: '正常词', matchType: 'contains', category: 'ad', action: 'log' }).word).toBeUndefined()
  })

  it('matchType/category/action 枚举非法时报错', () => {
    expect(validateWordForm({ word: 'x', matchType: 'bad', category: 'ad', action: 'log' }).matchType).toBeTruthy()
    expect(validateWordForm({ word: 'x', matchType: 'contains', category: 'bad', action: 'log' }).category).toBeTruthy()
    expect(validateWordForm({ word: 'x', matchType: 'contains', category: 'ad', action: 'bad' }).action).toBeTruthy()
  })

  it('全部合法无错误', () => {
    expect(validateWordForm({ word: 'x', matchType: 'regex', category: 'ad', action: 'reject' })).toEqual({})
  })
})
