// 通知类型标签与 Tab 分组(契约 3.7.1 type 枚举)
const TYPE_LABELS = { comment: '评论', reply: '回复', like: '点赞', favorite: '收藏', audit: '审核结果', report: '举报处理', system: '系统' }

export const NOTIFICATION_TABS = [
  { value: '', label: '全部', matches: null },
  { value: 'interact', label: '评论互动', matches: ['comment', 'reply'] },
  { value: 'like', label: '点赞收藏', matches: ['like', 'favorite'] },
  { value: 'audit', label: '审核与举报', matches: ['audit', 'report'] },
]

export function typeLabelOf(type) {
  return TYPE_LABELS[type] || '系统'
}
