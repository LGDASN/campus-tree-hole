// 帖子状态判断（契约 3.1.7）：原帖状态 → 「我的评论」里这条评论还能不能点进去
//
// ⚠️ 关键语义：**只有 published 才可跳转**。
//    - blocked   ：帖子被审核屏蔽 → 点进去只会拿到 20002「内容不可见」，且不该显示正文摘要
//    - pending   ：帖子待审，只有作者本人能在详情看到；评论者点进去同样 20002
//    - destroyed / deleted / null（帖子已删除，后端 post 为 null）→ 必然不可跳转
//
// 后端对非 published 的帖子**不再下发 contentSnippet**（摘要就是正文，
// 否则「我的评论」成了取被屏蔽内容的侧门）。
// 旧实现只判 destroyed/deleted，导致被屏蔽的帖子仍可点击、且正文摘要照常显示
// —— 已修正（见《前后端联调记录》P1-C18）。
export function isPostGone(status) {
  return status !== 'published'
}

/** 原帖不可见时的展示文案（按状态区分，别一律说"已销毁"） */
export function goneReasonText(status) {
  if (status === 'blocked') {
    return '原帖已被屏蔽，内容不可见'
  }
  if (status === 'pending') {
    return '原帖审核中，暂不可见'
  }
  return '原帖已删除或销毁'
}
