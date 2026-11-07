// 时间格式化：零依赖。后端出参是 LocalDateTime 的 ISO 串（如 2026-11-20T14:30:00）
export function formatDateTime(iso) {
  if (!iso || typeof iso !== 'string' || iso.length < 16) return ''
  const [date, time] = iso.split('T')
  if (!date || !time) return ''
  return `${date} ${time.slice(0, 5)}`
}
