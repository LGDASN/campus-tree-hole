// 通知偏好：**数据源在后端**（3.1.4 已回传三项，3.1.9 负责写）。
//
// 读：GET /user/me 的 likeNotify / favoriteNotify / commentNotify
// 写：PUT /user/privacy（部分更新语义，见 3.1.9）
//
// ⚠️ 旧方案是用 localStorage 做"本地镜像"（因为当时后端没有读接口）。
// 它的问题：换设备 / 清缓存 / 换浏览器后，页面显示的是默认值而不是后端的真实值，
// 用户会以为"我明明关过通知"。现在读接口补齐，镜像已删除（见《前后端联调记录》P1-C2）。

/** 后端字段缺失时的兜底值（与 user 表 DDL 默认值一致：三项默认开启） */
export const DEFAULTS = {
  likeNotify: true,
  favoriteNotify: true,
  commentNotify: true,
}

/** `/user/me` 响应 → 设置页的三个开关值 */
export function prefsFromMe(me) {
  return {
    likeNotify: me?.likeNotify ?? DEFAULTS.likeNotify,
    favoriteNotify: me?.favoriteNotify ?? DEFAULTS.favoriteNotify,
    commentNotify: me?.commentNotify ?? DEFAULTS.commentNotify,
  }
}

/**
 * 构造 `PUT /user/privacy` 的请求体。
 *
 * <p>刻意只取三项：`auditNotify` 后端恒为 `true`，提交它没有任何意义
 * （3.1.9 明确"不处理该字段"）。
 */
export function buildPrivacyPayload(prefs) {
  return {
    likeNotify: prefs.likeNotify,
    favoriteNotify: prefs.favoriteNotify,
    commentNotify: prefs.commentNotify,
  }
}
