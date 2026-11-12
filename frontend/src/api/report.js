import request from '@/utils/request'

// 举报(接口文档 3.6):举报人身份绝不返回给被举报方
export function getReportReasons() {
  return request.get('/reports/reasons')
}

export function submitReport(data) {
  return request.post('/reports', data)
}

export function getMyReports(params) {
  return request.get('/reports/mine', { params })
}
