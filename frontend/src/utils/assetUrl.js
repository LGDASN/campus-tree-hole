// 上传资源路径（契约 3.2.1：返回相对路径 /uploads/...，前端拼接 baseURL 展示）。
// 后端 context-path=/api/v1，静态资源挂在 context 下，真实访问路径是 /api/v1/uploads/**。
export const BASE_URL = '/api/v1'

export function assetUrl(url) {
  if (!url) return ''
  if (url.startsWith('/uploads/')) return BASE_URL + url
  return url // data: URI(mock 模式)与完整 http(s) 地址原样返回
}
