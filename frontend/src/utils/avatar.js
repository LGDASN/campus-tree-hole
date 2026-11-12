// 头像种子 → 颜色（契约 3.4.4：avatarSeed 由前端本地生成几何头像，服务端不传图片）
const PALETTE = ['#8b5cf6', '#0ea5e9', '#f59e0b', '#10b981', '#ef4444', '#ec4899', '#6366f1', '#14b8a6']

export function avatarColor(seed) {
  if (!seed) return PALETTE[0]
  let hash = 0
  for (const ch of String(seed)) hash = (hash * 31 + ch.codePointAt(0)) >>> 0
  return PALETTE[hash % PALETTE.length]
}
