// 敏感词表单校验(接口文档 3.9.2):枚举值与《数据库设计.md》第三节逐字一致
export const MATCH_TYPES = ['exact', 'contains', 'regex']
export const WORD_CATEGORIES = ['politics', 'porn', 'abuse', 'ad', 'privacy', 'self_harm', 'other']
export const WORD_ACTIONS = ['log', 'replace', 'intercept', 'reject']

export function validateWordForm({ word, matchType, category, action }) {
  const errors = {}
  if (!word || !String(word).trim()) errors.word = '词条内容必填'
  else if (String(word).length > 128) errors.word = '词条最长 128 字'
  if (!MATCH_TYPES.includes(matchType)) errors.matchType = '匹配方式非法'
  if (!WORD_CATEGORIES.includes(category)) errors.category = '分类非法'
  if (!WORD_ACTIONS.includes(action)) errors.action = '动作非法'
  return errors
}
