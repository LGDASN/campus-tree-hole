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

export function ttlLabelOf(value) {
  return TTL_OPTIONS.find((o) => o.value === value)?.label || `${value} 秒`
}
