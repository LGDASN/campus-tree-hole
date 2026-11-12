// 隐私设置的本地镜像：后端只有 PUT /user/privacy（无查询接口），
// 初始值以本地镜像为准（换设备/清缓存后显示默认值，属已接受的显示层代价，见 spec 3.6）。
const KEY = 'treehole_privacy'
const DEFAULTS = { likeNotify: true, favoriteNotify: true, commentNotify: true }

export function buildPrivacyPayload(prefs) {
  // 刻意只取三项：auditNotify 后端恒为 true，提交或镜像它都是错误
  return {
    likeNotify: prefs.likeNotify,
    favoriteNotify: prefs.favoriteNotify,
    commentNotify: prefs.commentNotify,
  }
}

export function loadPrivacyPrefs() {
  try {
    const saved = JSON.parse(localStorage.getItem(KEY) || 'null')
    if (saved && typeof saved === 'object') {
      return { ...DEFAULTS, ...saved }
    }
  } catch {
    // 损坏数据回退默认值
  }
  return { ...DEFAULTS }
}

export function savePrivacyPrefs(prefs) {
  localStorage.setItem(KEY, JSON.stringify(buildPrivacyPayload(prefs)))
}
