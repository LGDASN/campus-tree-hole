// 上传预校验（接口文档 3.2.1）：与后端一致 —— 仅 JPEG/PNG/GIF，明确拒绝 WebP
// （后端 JDK 无法解码 WebP 就必然无法剥离 EXIF，宁可用不了也不能放行带 GPS 的图）
export const MAX_SIZE = 10 * 1024 * 1024
const ALLOWED_TYPES = ['image/jpeg', 'image/png', 'image/gif']

export function validateImageFile(file) {
  if (!file) return { valid: false, message: '未选择文件' }
  if (!ALLOWED_TYPES.includes(file.type)) {
    return { valid: false, message: '暂不支持 WebP 格式，请使用 JPEG / PNG / GIF 图片' }
  }
  if (file.size > MAX_SIZE) {
    return { valid: false, message: '单张图片不能超过 10MB' }
  }
  return { valid: true, message: null }
}
