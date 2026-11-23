// 定时销毁档位（契约 3.4.1：ttl 用秒；BR-013：≤24h 需二次确认）
export const TTL_OPTIONS = [
  { value: 3600, label: '1 小时' },
  { value: 21600, label: '6 小时' },
  { value: 86400, label: '24 小时' },
  { value: 604800, label: '7 天' },
  { value: 0, label: '永久' },
]
export const DEFAULT_TTL = 86400
const CONFIRM_MAX = 86400

export function ttlNeedsConfirm(ttl) {
  return ttl > 0 && ttl <= CONFIRM_MAX
}

/**
 * TTL 的人类可读标签。
 *
 * ⭐ 档位可由管理员在参数中心增删（如 2 小时、3 天），因此不能只查内置表；
 * 未知值按秒数做最自然的换算，保证发布页和参数页都不会出现「7200 秒」这种读起来费劲的文案。
 */
export function ttlLabelOf(value) {
  const known = TTL_OPTIONS.find((o) => o.value === value)
  if (known) return known.label
  const s = Number(value)
  if (!Number.isFinite(s)) return String(value)
  if (s === 0) return '永久'
  if (s % 86400 === 0) return `${s / 86400} 天`
  if (s % 3600 === 0) return `${s / 3600} 小时`
  if (s % 60 === 0) return `${s / 60} 分钟`
  return `${s} 秒`
}
