// 相对时间与 TTL 销毁倒计时文案（文档阶段三任务 9）
export function timeAgo(iso, now = Date.now()) {
  if (!iso || typeof iso !== 'string') return ''
  const t = new Date(iso).getTime()
  if (Number.isNaN(t)) return ''
  const diff = now - t
  if (diff < 60000) return '刚刚'
  const m = Math.floor(diff / 60000)
  if (m < 60) return `${m} 分钟前`
  const h = Math.floor(m / 60)
  if (h < 24) return `${h} 小时前`
  const d = Math.floor(h / 24)
  if (d < 7) return `${d} 天前`
  return iso.slice(0, 10)
}

export function ttlLabel(destroyAt, now = Date.now()) {
  if (!destroyAt) return '永久保留'
  const t = new Date(destroyAt).getTime()
  if (Number.isNaN(t)) return ''
  const diff = t - now
  if (diff <= 0) return '已销毁'
  const h = Math.floor(diff / 3600000)
  if (h < 1) return '1 小时内销毁'
  return `${h} 小时后销毁`
}
