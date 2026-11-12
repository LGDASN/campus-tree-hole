// 审核台工具(接口文档 3.8)
const PRIORITY_META = {
  urgent: { label: '紧急', type: 'danger' },
  high: { label: '高', type: 'warning' },
  medium: { label: '中', type: 'primary' },
  low: { label: '低', type: 'info' },
  unknown: { label: '未知', type: 'info' },
}

export function priorityMeta(priority) {
  return PRIORITY_META[priority] || PRIORITY_META.unknown
}

// 超时高亮:按时间解析比较,绝不直接比字符串
export function isDeadlinePassed(deadlineAt, now = Date.now()) {
  if (!deadlineAt) return false
  const t = new Date(deadlineAt).getTime()
  if (Number.isNaN(t)) return false
  return t < now
}

// 契约 3.8.3:result=ban 时 banDays 条件必填(0=永久);其余 result 不带 banDays 键
export function buildHandleRequest({ result, reasonCode, reasonDetail, banDays }) {
  const req = { result, reasonCode, reasonDetail: reasonDetail || '' }
  if (result === 'ban') req.banDays = banDays
  return req
}
