// 游客浏览学校缓存（契约 3.4.4：未登录时列表必须传 school，前端从上次选择带上）
const KEY = 'treehole_guest_school'

export function getGuestSchool() {
  return localStorage.getItem(KEY) || null
}

export function saveGuestSchool(name) {
  localStorage.setItem(KEY, name)
}
