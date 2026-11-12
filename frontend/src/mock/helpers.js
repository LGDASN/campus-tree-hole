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

// 保序分页:list 已按业务顺序排好(如审核队列按优先级),不做重排;游标 = 上页最后一条的 id
export function paginateOrdered(list, cursor, size) {
  const startIdx = cursor == null ? 0 : list.findIndex((x) => x.id === cursor) + 1
  if (startIdx < 0) return { list: [], nextCursor: null, hasMore: false }
  const slice = list.slice(startIdx, startIdx + size + 1) // 多取一条判 hasMore
  const hasMore = slice.length > size
  const page = slice.slice(0, size)
  return { list: page, nextCursor: hasMore ? page[page.length - 1].id : null, hasMore }
}

const SEVERITY = { reject: 3, intercept: 2, replace: 1, log: 0 }

// mock 敏感词检测:与真实引擎同语义 —— 取最严重动作;replace 时返回打码文本
export function matchWords(text, words) {
  const hits = words.filter(
    (w) => w.enabled !== false && (text.includes(w.word) || (w.matchType === 'exact' && text === w.word)),
  )
  if (!hits.length) return { action: null, matches: [], replacedText: text }
  const worst = hits.reduce((a, b) => (SEVERITY[b.action] > SEVERITY[a.action] ? b : a), hits[0])
  let replacedText = text
  for (const h of hits) {
    if (h.action === 'replace') replacedText = replacedText.split(h.word).join('*'.repeat(h.word.length))
  }
  return {
    action: worst.action,
    matches: hits.map((h) => ({ word: h.word, category: h.category, action: h.action })),
    replacedText,
  }
}
