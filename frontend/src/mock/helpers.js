// mock 纯函数：分页与过滤语义刻意与真实后端一致（契约 3.4.4 / 3.1.6）

export function paginateByIdDesc(list, cursor, size) {
  const sorted = [...list].sort((a, b) => b.id - a.id)
  const startIdx = cursor == null ? 0 : sorted.findIndex((p) => p.id === cursor) + 1
  if (startIdx < 0) return { list: [], nextCursor: null, hasMore: false }
  const slice = sorted.slice(startIdx, startIdx + size + 1) // 多取一条判 hasMore（与 CursorResult.of 同思路）
  const hasMore = slice.length > size
  const page = slice.slice(0, size)
  return { list: page, nextCursor: hasMore ? page[page.length - 1].id : null, hasMore }
}

export function filterPosts(posts, { emotionTag, keyword, school } = {}) {
  return posts.filter((p) => {
    // 四层过滤链(契约 3.4.4):仅 published 进公开列表(pending/blocked/limited/destroyed 均不出现)
    if (p.status !== 'published') return false
    if (school && p.school !== school) return false
    if (emotionTag && p.emotionTag !== emotionTag) return false
    if (keyword && !(p.content || '').includes(keyword)) return false
    return true
  })
}
