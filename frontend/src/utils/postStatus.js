// 帖子状态判断（契约 3.1.7：原帖销毁/删除时，我的评论置灰且不可跳转）
export function isPostGone(status) {
  return status === 'destroyed' || status === 'deleted'
}
