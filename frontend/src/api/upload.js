import request from '@/utils/request'

// 图片上传（接口文档 3.2.1）：multipart，服务端强制剥离 EXIF
export function uploadImage(file) {
  const formData = new FormData()
  formData.append('file', file)
  return request.post('/upload/image', formData)
}
