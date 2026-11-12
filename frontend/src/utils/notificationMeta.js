// 通知类型标签(契约 3.7.1 type 枚举)
const TYPE_LABELS = { comment: '评论', reply: '回复', like: '点赞', favorite: '收藏', audit: '审核结果', report: '举报处理', system: '系统' }

export function typeLabelOf(type) {
  return TYPE_LABELS[type] || '系统'
}
