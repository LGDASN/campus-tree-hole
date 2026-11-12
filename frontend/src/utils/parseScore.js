// 阶段六 deferred minor ⑦:AiLabels 分数筛选 NaN 防御,纯函数
// 返回语义:undefined=空/未填(不过滤);null=非法(调用方须 warning 并中止);number=合法且 ∈[0,1]
export function parseScore(input) {
  if (input == null) return undefined
  const s = String(input).trim()
  if (s === '') return undefined
  const n = Number(s)
  if (!Number.isFinite(n) || n < 0 || n > 1) return null
  return n
}
