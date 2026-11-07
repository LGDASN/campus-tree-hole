import request from '@/utils/request'

// 学校管理（接口文档 3.12）：注册页下拉用公开列表；管理端三接口仅管理员
export function getSchools() {
  return request.get('/schools')
}

export function getAdminSchools() {
  return request.get('/admin/schools')
}

export function createSchool(data) {
  return request.post('/admin/schools', data)
}

export function updateSchoolStatus(id, data) {
  return request.put(`/admin/schools/${id}/status`, data)
}
