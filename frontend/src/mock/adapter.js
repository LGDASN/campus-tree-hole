// 自定义 axios adapter：按接口文档契约返回 {code, message, data}，只用于开发演示。
// 真实后端就绪后设 VITE_USE_MOCK=false 即切回（见 request.js）。
import { db, identityNames, me, schools } from './db'
import { filterPosts, paginateByIdDesc } from './helpers'

const delay = (ms = 120) => new Promise((r) => setTimeout(r, ms))
const ok = (data) => ({ status: 200, statusText: 'OK', headers: {}, config: {}, data: { code: 0, message: 'success', data } })
const fail = (code, message) => ({ status: 200, statusText: 'OK', headers: {}, config: {}, data: { code, message, data: null } })

const DATA_URI =
  'data:image/svg+xml;utf8,' +
  encodeURIComponent(
    '<svg xmlns="http://www.w3.org/2000/svg" width="400" height="300"><rect width="400" height="300" fill="#4f5b93"/><circle cx="200" cy="150" r="60" fill="#8b9dc3"/></svg>',
  )

const iso = (offsetMs) => {
  const d = new Date(Date.now() + offsetMs)
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

function requireLogin(auth) {
  if (!auth || !auth.includes('mock-token')) return fail(10002, '登录已过期，请重新登录')
  return null
}

function identityFor(seedName) {
  return {
    anonymousIdentityId: db.nextIdentityId(),
    displayName: seedName,
    avatarSeed: `seed-${Math.floor(Math.random() * 999)}`,
    scope: 'post',
    expireAt: null,
  }
}

function paginatePosts(posts, cursor, size) {
  const result = paginateByIdDesc(posts, cursor, size)
  return { list: result.list, nextCursor: result.nextCursor, hasMore: result.hasMore }
}

export async function mockAdapter(config) {
  await delay()
  const method = (config.method || 'get').toLowerCase()
  const url = (config.url || '').split('?')[0]
  const params = config.params || {}
  const auth = config.headers?.Authorization || config.headers?.get?.('Authorization') || ''
  let body = config.data
  if (body && !(body instanceof FormData) && typeof body === 'string') {
    try {
      body = JSON.parse(body)
    } catch {
      body = {}
    }
  }
  if (body instanceof FormData) body = {}
  body = body || {}

  const size = Math.min(Number(params.size) || 10, 20)
  const cursor = params.cursor ? Number(params.cursor) : null

  // ===== 认证 =====
  if (url === '/auth/login' && method === 'post') {
    return ok({ token: 'mock-token', userId: me.userId, role: me.role, school: me.school, status: me.status })
  }
  if (url === '/auth/register' && method === 'post') {
    if (!body.agreed) return fail(10001, '请先阅读并同意《社区公约》与《隐私政策》')
    return ok({ token: 'mock-token', userId: me.userId, role: me.role, school: body.school || '演示大学', status: 'normal' })
  }
  if (url === '/auth/logout' && method === 'post') return ok(null)

  // ===== 用户中心 =====
  if (url === '/user/me' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    return ok({ ...me })
  }
  if (url === '/user/privacy' && method === 'put') {
    const err = requireLogin(auth)
    if (err) return err
    return ok(null)
  }
  if (url === '/user/posts' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    let mine = db.posts.filter((p) => p.mine)
    if (params.status) mine = mine.filter((p) => p.status === params.status)
    const page = paginateByIdDesc(mine, cursor, size)
    const list = page.list.map((p) => ({
      postId: p.postId, displayName: p.displayName, content: p.content, emotionTag: p.emotionTag,
      status: p.status, imageCount: p.images.length, likeCount: p.likeCount, commentCount: p.commentCount,
      favoriteCount: p.favoriteCount, destroyAt: p.destroyAt, createdAt: p.createdAt,
    }))
    return ok({ list, nextCursor: page.nextCursor, hasMore: page.hasMore })
  }
  if (url === '/user/comments' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    // 先补 id(commentId)再分页 —— paginateByIdDesc 按 id 排序取游标
    const mineComments = db.comments.filter((c) => c.mine).map((c) => ({ ...c, id: c.commentId }))
    const page = paginateByIdDesc(mineComments, cursor, size)
    const list = page.list.map((c) => {
      const post = db.posts.find((p) => p.postId === c.postId)
      return {
        commentId: c.commentId, content: c.content, displayName: c.displayName, status: c.status,
        createdAt: c.createdAt,
        post: { postId: c.postId, contentSnippet: (post?.content || '').slice(0, 30), status: post?.status || 'destroyed' },
      }
    })
    return ok({ list, nextCursor: page.nextCursor, hasMore: page.hasMore })
  }
  if (url === '/user/favorites' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    const favPosts = db.posts.filter((p) => db.favorites.has(String(p.postId)))
    const page = paginateByIdDesc(favPosts, cursor, size)
    const list = page.list.map((p) => ({ ...p, liked: db.likes.has(String(p.postId)), favorited: true }))
    return ok({ list, nextCursor: page.nextCursor, hasMore: page.hasMore })
  }

  // ===== 学校 =====
  if (url === '/schools' && method === 'get') return ok(schools.filter((s) => s.enabled).map((s) => ({ id: s.id, name: s.name })))
  if (url === '/admin/schools' && method === 'get') return ok(schools)
  if (url === '/admin/schools' && method === 'post') {
    schools.push({ id: schools.length + 1, name: body.name, enabled: true, userCount: 0, postCount: 0 })
    return ok(schools[schools.length - 1])
  }
  const schoolStatusMatch = url.match(/^\/admin\/schools\/(\d+)\/status$/)
  if (schoolStatusMatch && method === 'put') {
    const school = schools.find((s) => s.id === Number(schoolStatusMatch[1]))
    if (!school) return fail(10004, '学校不存在')
    if (!body.enabled && schools.filter((s) => s.enabled).length === 1) return fail(10001, '不允许停用最后一所启用中的学校')
    school.enabled = body.enabled
    return ok(null)
  }

  // ===== 匿名身份 =====
  if (url === '/anonymous/identity' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    return ok(identityFor(identityNames[Math.floor(Math.random() * identityNames.length)]))
  }
  if (url === '/anonymous/identity/regenerate' && method === 'post') {
    const err = requireLogin(auth)
    if (err) return err
    let name = identityNames[Math.floor(Math.random() * identityNames.length)]
    let guard = 0
    while (name === body.exclude && guard++ < 10) name = identityNames[Math.floor(Math.random() * identityNames.length)]
    return ok(identityFor(name))
  }

  // ===== 上传 =====
  if (url === '/upload/image' && method === 'post') {
    const err = requireLogin(auth)
    if (err) return err
    return ok({ url: DATA_URI, thumbUrl: DATA_URI, sizeBytes: 2048, mimeType: 'image/svg+xml', exifStripped: true, width: 400, height: 300 })
  }

  // ===== 帖子 =====
  if (url === '/posts' && method === 'get') {
    if (!params.school) return fail(10001, '未登录时需指定学校')
    const filtered = filterPosts(db.posts, { school: params.school, emotionTag: params.emotionTag })
    return ok(paginatePosts(filtered, cursor, size))
  }
  if (url === '/posts/search' && method === 'get') {
    if (!params.keyword || params.keyword.length > 32) return fail(10001, '关键词须为 1-32 字')
    if (!params.school) return fail(10001, '未登录时需指定学校')
    const filtered = filterPosts(db.posts, { school: params.school, keyword: params.keyword })
    return ok(paginatePosts(filtered, cursor, size))
  }
  if (url === '/posts' && method === 'post') {
    const err = requireLogin(auth)
    if (err) return err
    const content = (body.content || '').trim()
    if (!content || content.length > 2000) return fail(10001, '正文须为 1-2000 字')
    if (content.includes('违规')) return fail(10001, '内容包含违规信息，请修改后重试')
    const pending = content.includes('傻')
    const ttl = body.ttl ?? 86400
    const id = db.nextPostId()
    db.posts.unshift({
      postId: id, id, displayName: '今晚的橘猫', avatarSeed: `seed-${id}`, content,
      images: body.images || [], emotionTag: body.emotionTag || 'none', ipRegion: '江西',
      status: pending ? 'pending' : 'published', likeCount: 0, commentCount: 0, favoriteCount: 0,
      liked: false, favorited: false, destroyAt: ttl === 0 ? null : iso(ttl * 1000), createdAt: iso(0),
      school: me.school, mine: true,
    })
    return ok({ postId: id, status: pending ? 'pending' : 'published', displayName: '今晚的橘猫', destroyAt: ttl === 0 ? null : iso(ttl * 1000) })
  }
  const postMatch = url.match(/^\/posts\/(\d+)$/)
  if (postMatch && method === 'get') {
    const post = db.posts.find((p) => p.postId === Number(postMatch[1]))
    if (!post) return fail(10004, '帖子不存在')
    if (post.status === 'destroyed') return fail(20002, '内容已销毁')
    const aiReply =
      post.emotionTag === 'anxious' && post.commentCount > 0
        ? {
            replyId: 7,
            content: '看到你的分享了，期末确实很累，记得给自己留点休息时间。需要的话，学校的心理中心随时欢迎你。',
            isAiGenerated: true,
            aiDisclosureText: '本回复由 AI 生成',
          }
        : null
    return ok({ ...post, liked: db.likes.has(String(post.postId)), favorited: db.favorites.has(String(post.postId)), isAuthor: post.mine, aiReply })
  }
  if (postMatch && method === 'delete') return ok(null)
  if (postMatch && method === 'put') return ok({ postId: Number(postMatch[1]), status: 'published' })

  // ===== 评论与互动 =====
  const likeMatch = url.match(/^\/posts\/(\d+)\/like$/)
  if (likeMatch && method === 'post') {
    const err = requireLogin(auth)
    if (err) return err
    const post = db.posts.find((p) => p.postId === Number(likeMatch[1]))
    if (!post) return fail(10004, '帖子不存在')
    const key = likeMatch[1]
    const wasLiked = db.likes.has(key)
    if (body.cancel) {
      db.likes.delete(key)
      if (wasLiked) post.likeCount = Math.max(0, post.likeCount - 1)
    } else if (!wasLiked) {
      db.likes.add(key)
      post.likeCount += 1
    }
    return ok({ liked: db.likes.has(key), likeCount: post.likeCount })
  }
  const favMatch = url.match(/^\/posts\/(\d+)\/favorite$/)
  if (favMatch && method === 'post') {
    const err = requireLogin(auth)
    if (err) return err
    const post = db.posts.find((p) => p.postId === Number(favMatch[1]))
    if (!post) return fail(10004, '帖子不存在')
    const key = favMatch[1]
    const wasFav = db.favorites.has(key)
    if (body.cancel) {
      db.favorites.delete(key)
      if (wasFav) post.favoriteCount = Math.max(0, post.favoriteCount - 1)
    } else if (!wasFav) {
      db.favorites.add(key)
      post.favoriteCount += 1
    }
    return ok({ favorited: db.favorites.has(key), favoriteCount: post.favoriteCount })
  }
  const commentsMatch = url.match(/^\/posts\/(\d+)\/comments$/)
  if (commentsMatch && method === 'get') {
    const postId = Number(commentsMatch[1])
    const post = db.posts.find((p) => p.postId === postId)
    if (!post) return fail(10004, '帖子不存在')
    // 先 shape(补 id 供分页排序),再分页 —— 契约 3.5.2:时间正序
    const all = db.comments
      .filter((c) => c.postId === postId && c.status !== 'deleted')
      .map((c) => ({
        id: c.commentId,
        commentId: c.commentId, displayName: c.displayName, avatarSeed: c.avatarSeed, content: c.content,
        replyToName: null, likeCount: c.likeCount, createdAt: c.createdAt, replies: [], isAuthor: c.isAuthor, status: c.status,
        parentId: c.parentId,
      }))
    if (params.parentId) {
      const page = paginateByIdDesc(all.filter((c) => c.parentId === Number(params.parentId)), cursor, size)
      return ok({ list: page.list.reverse(), nextCursor: page.nextCursor, hasMore: page.hasMore })
    }
    const parents = all.filter((c) => !c.parentId)
    const page = paginateByIdDesc(parents, cursor, size)
    const list = page.list.map((c) => ({
      ...c,
      replies: all.filter((r) => r.parentId === c.commentId).slice(0, 3),
    }))
    return ok({ list: list.reverse(), nextCursor: page.nextCursor, hasMore: page.hasMore })
  }
  if (commentsMatch && method === 'post') {
    const err = requireLogin(auth)
    if (err) return err
    const postId = Number(commentsMatch[1])
    const post = db.posts.find((p) => p.postId === postId)
    if (!post || post.status === 'destroyed') return fail(20002, '内容已销毁')
    const content = (body.content || '').trim()
    if (!content || content.length > 1000) return fail(10001, '评论须为 1-1000 字')
    if (body.parentId) {
      const parent = db.comments.find((c) => c.commentId === body.parentId)
      if (!parent || parent.parentId) return fail(10001, '只允许回复一级评论')
    }
    const id = db.nextCommentId()
    const pending = content.includes('傻')
    db.comments.push({
      commentId: id, postId, parentId: body.parentId || null, displayName: '今晚的橘猫', avatarSeed: 'cat-1',
      content, isAuthor: post.mine, likeCount: 0, status: pending ? 'pending' : 'published', mine: true, createdAt: iso(0),
    })
    return ok({ commentId: id, displayName: '今晚的橘猫', status: pending ? 'pending' : 'published', createdAt: iso(0) })
  }
  const commentMatch = url.match(/^\/comments\/(\d+)$/)
  if (commentMatch && method === 'delete') return ok(null)

  return fail(10004, '资源不存在')
}
