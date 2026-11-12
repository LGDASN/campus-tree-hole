// 自定义 axios adapter：按接口文档契约返回 {code, message, data}，只用于开发演示。
// 真实后端就绪后设 VITE_USE_MOCK=false 即切回（见 request.js）。
import {
  auditReasons, db, identityNames, me, mockAiConfig, mockAiLabels, mockAuditTasks,
  mockNotifications, mockOperationLogs, mockParams, mockReports, mockUsers, mockWords,
  reportReasonsMock, schools,
} from './db'
import { filterPosts, matchWords, paginateByIdDesc, paginateOrdered } from './helpers'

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
    // 敏感词检测读 mock 词库(/words 管理页改动即时生效,演示热更新闭环)
    const check = matchWords(content, mockWords)
    if (check.action === 'reject') return fail(10001, '内容包含违规信息，请修改后重试')
    const pending = check.action === 'intercept'
    const displayContent = check.replacedText
    const ttl = body.ttl ?? 86400
    const id = db.nextPostId()
    db.posts.unshift({
      postId: id, id, displayName: '今晚的橘猫', avatarSeed: `seed-${id}`, content: displayContent,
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
    // 敏感词检测读 mock 词库(与发帖同引擎)
    const check = matchWords(content, mockWords)
    if (check.action === 'reject') return fail(10001, '内容包含违规信息,请修改后重试')
    const pending = check.action === 'intercept'
    db.comments.push({
      commentId: id, postId, parentId: body.parentId || null, displayName: '今晚的橘猫', avatarSeed: 'cat-1',
      content: check.replacedText, isAuthor: post.mine, likeCount: 0, status: pending ? 'pending' : 'published', mine: true, createdAt: iso(0),
    })
    return ok({ commentId: id, displayName: '今晚的橘猫', status: pending ? 'pending' : 'published', createdAt: iso(0) })
  }
  const commentMatch = url.match(/^\/comments\/(\d+)$/)
  if (commentMatch && method === 'delete') return ok(null)

  // ===== 审核(3.8) =====
  if (url === '/audit/reasons' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    return ok(auditReasons)
  }
  if (url === '/audit/tasks' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    // 与真实后端 FIELD() 排序同语义:urgent > high > medium > low,再用保序分页(不得按 id 重排)
    const RANK = { urgent: 0, high: 1, medium: 2, low: 3 }
    const ordered = mockAuditTasks
      .filter((t) => t.status === (params.status || 'pending'))
      .filter((t) => !params.source || t.source === params.source)
      .filter((t) => !params.priority || t.priority === params.priority)
      .sort((a, b) => (RANK[a.priority] ?? 4) - (RANK[b.priority] ?? 4))
      .map((t) => ({ ...t, id: t.taskId }))
    const page = paginateOrdered(ordered, cursor, size)
    const list = page.list.map((t) => ({
      taskId: t.taskId, targetType: t.targetType, targetId: t.targetId, source: t.source, priority: t.priority,
      machineScore: t.machineScore, anonymousIdentityId: 88, displayName: t.displayName,
      contentPreview: t.contentPreview, imageCount: t.imageCount, reportCount: t.reportCount,
      reportReasons: t.reportReasons, deadlineAt: t.deadlineAt, createdAt: t.createdAt,
    }))
    return ok({ list, nextCursor: page.nextCursor, hasMore: page.hasMore })
  }
  const auditMatch = url.match(/^\/audit\/tasks\/(\d+)$/)
  if (auditMatch && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    const t = mockAuditTasks.find((x) => x.taskId === Number(auditMatch[1]))
    if (!t) return fail(10004, '任务不存在')
    return ok({
      taskId: t.taskId, targetType: t.targetType, targetId: t.targetId, source: t.source, priority: t.priority,
      status: t.status, anonymousIdentityId: 88, displayName: t.displayName, content: t.content,
      images: t.images, emotionTag: t.emotionTag, ipRegion: '江西', postStatus: 'published',
      createdAt: t.createdAt, aiLabel: t.aiLabel, reports: t.reports, previousViolations: t.previousViolations,
    })
  }
  const auditHandleMatch = url.match(/^\/audit\/tasks\/(\d+)\/handle$/)
  if (auditHandleMatch && method === 'post') {
    const err = requireLogin(auth)
    if (err) return err
    const t = mockAuditTasks.find((x) => x.taskId === Number(auditHandleMatch[1]))
    if (!t) return fail(10004, '任务不存在')
    if (t.status === 'done') return fail(20006, '任务已被其他审核员处理')
    if (!body.reasonCode) return fail(10001, '请选择处置理由')
    if (body.result === 'ban' && body.banDays == null) return fail(10001, '封号需填写天数')
    t.status = 'done'
    return ok({ taskId: t.taskId, postStatus: body.result === 'block' || body.result === 'ban' ? 'blocked' : 'published', notified: true })
  }

  // ===== 词库(3.9) =====
  if (url === '/words' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    let list = mockWords
    if (params.keyword) list = list.filter((w) => w.word.includes(params.keyword))
    if (params.category) list = list.filter((w) => w.category === params.category)
    if (params.action) list = list.filter((w) => w.action === params.action)
    if (params.enabled != null) list = list.filter((w) => String(w.enabled) === String(params.enabled))
    const pageNum = Math.max(Number(params.page) || 1, 1)
    const pageSize = Math.min(Number(params.size) || 20, 100)
    const start = (pageNum - 1) * pageSize
    return ok({ list: list.slice(start, start + pageSize), total: list.length, page: pageNum, size: pageSize })
  }
  if (url === '/words' && method === 'post') {
    const err = requireLogin(auth)
    if (err) return err
    const id = (mockWords[mockWords.length - 1]?.wordId || 0) + 1
    mockWords.push({ wordId: id, word: body.word, matchType: body.matchType, category: body.category, action: body.action, enabled: body.enabled ?? true, hitCount: 0, remark: body.remark || '', createdAt: iso(0), updatedAt: iso(0) })
    return ok({ wordId: id, reloaded: true, reloadCostMs: 1 })
  }
  const wordMatch = url.match(/^\/words\/(\d+)$/)
  if (wordMatch && method === 'put') {
    const w = mockWords.find((x) => x.wordId === Number(wordMatch[1]))
    if (!w) return fail(10004, '词条不存在')
    Object.assign(w, body)
    return ok({ wordId: w.wordId, reloaded: true, reloadCostMs: 1 })
  }
  if (wordMatch && method === 'delete') {
    const idx = mockWords.findIndex((x) => x.wordId === Number(wordMatch[1]))
    if (idx < 0) return fail(10004, '词条不存在')
    mockWords.splice(idx, 1)
    return ok({ reloaded: true })
  }
  if (url === '/words/test' && method === 'post') {
    const err = requireLogin(auth)
    if (err) return err
    const text = (body.text || '').trim()
    if (!text || text.length > 2000) return fail(10001, '文本须为 1-2000 字')
    const r = matchWords(text, mockWords)
    return ok({
      normalizedText: text,
      matched: r.action !== null,
      finalAction: r.action,
      costMs: 0,
      matches: r.matches.map((m, i) => ({ word: m.word, category: m.category, action: m.action, start: i, end: i + m.word.length, matchedForm: m.word })),
    })
  }

  // ===== 操作日志(3.11.3,只读) =====
  if (url === '/admin/operation-logs' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    let list = mockOperationLogs
    if (params.action) list = list.filter((l) => l.action === params.action)
    if (params.targetType) list = list.filter((l) => l.targetType === params.targetType)
    if (params.targetId) list = list.filter((l) => String(l.targetId) === String(params.targetId))
    const pageNum = Math.max(Number(params.page) || 1, 1)
    const pageSize = Math.min(Number(params.size) || 20, 100)
    const start = (pageNum - 1) * pageSize
    return ok({ list: list.slice(start, start + pageSize), total: list.length, page: pageNum, size: pageSize })
  }

  // ===== 举报(3.6) =====
  if (url === '/reports/reasons' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    return ok(reportReasonsMock)
  }
  if (url === '/reports' && method === 'post') {
    const err = requireLogin(auth)
    if (err) return err
    const reason = reportReasonsMock.find((r) => r.code === body.reasonCode)
    if (!reason) return fail(10001, '举报理由非法')
    if (mockReports.some((r) => r.targetType === body.targetType && r.targetId === body.targetId && r.mine)) {
      return fail(20004, '你已举报过该内容')
    }
    const id = (mockReports[mockReports.length - 1]?.reportId || 300) + 1
    const merged = mockReports.some((r) => r.targetType === body.targetType && r.targetId === body.targetId)
    mockReports.push({
      reportId: id, targetType: body.targetType, targetId: body.targetId, reasonCode: body.reasonCode,
      reasonName: reason.name, reasonDetail: body.reasonDetail || '', evidenceUrls: body.evidenceUrls || [],
      status: 'pending', handleResult: null, handledAt: null, createdAt: iso(0), mine: true,
    })
    const data = { reportId: id, status: 'pending', merged }
    if (body.reasonCode === 'self_harm') {
      data.crisisIntervention = true // 危机干预:不限制内容
      data.helpText = '如果你或身边的人正面临心理危机，可拨打全国心理援助热线 12356，或联系学校心理中心。我们不会限制这条内容，只希望你能得到帮助。' // 阶段六 minor ⑨:与真实后端契约对齐
    }
    return ok(data)
  }
  if (url === '/reports/mine' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    let mine = mockReports.filter((r) => r.mine)
    if (params.status) mine = mine.filter((r) => r.status === params.status)
    const page = paginateByIdDesc(mine.map((r) => ({ ...r, id: r.reportId })), cursor, size)
    const STATUS_NAMES = { pending: '处理中', valid: '举报成立', invalid: '举报不成立', duplicate: '重复举报' }
    const list = page.list.map((r) => ({
      reportId: r.reportId, targetType: r.targetType, targetId: r.targetId, reasonCode: r.reasonCode,
      reasonName: r.reasonName, status: r.status, statusName: STATUS_NAMES[r.status] || r.status,
      handleResult: r.handleResult, handledAt: r.handledAt, createdAt: r.createdAt,
    }))
    return ok({ list, nextCursor: page.nextCursor, hasMore: page.hasMore })
  }

  // ===== 通知(3.7) =====
  if (url === '/notifications' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    let list = mockNotifications
    if (params.type) list = list.filter((n) => n.type === params.type)
    const page = paginateByIdDesc(list.map((n) => ({ ...n, id: n.notificationId })), cursor, size)
    return ok({ list: page.list, nextCursor: page.nextCursor, hasMore: page.hasMore })
  }
  if (url === '/notifications/unread-count' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    return ok({ unreadCount: mockNotifications.filter((n) => !n.isRead).length })
  }
  const readMatch = url.match(/^\/notifications\/(\d+)\/read$/)
  if (readMatch && method === 'put') {
    const err = requireLogin(auth)
    if (err) return err
    const n = mockNotifications.find((x) => x.notificationId === Number(readMatch[1]))
    if (!n) return fail(10004, '通知不存在')
    n.isRead = true
    return ok(null)
  }
  if (url === '/notifications/read-all' && method === 'put') {
    const err = requireLogin(auth)
    if (err) return err
    const updated = mockNotifications.filter((n) => !n.isRead)
    updated.forEach((n) => { n.isRead = true })
    return ok({ updatedCount: updated.length })
  }

  // ===== AI(3.10) =====
  if (url === '/ai/labels' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    let list = mockAiLabels
    if (params.minScore != null) list = list.filter((l) => l.riskScore >= Number(params.minScore))
    if (params.maxScore != null) list = list.filter((l) => l.riskScore <= Number(params.maxScore))
    if (params.falsePositive != null) list = list.filter((l) => String(l.isFalsePositive) === String(params.falsePositive))
    const page = paginateByIdDesc(list.map((l) => ({ ...l, id: l.labelId, anonymousIdentityId: 88 })), cursor, size)
    return ok({ list: page.list, nextCursor: page.nextCursor, hasMore: page.hasMore })
  }
  const fpMatch = url.match(/^\/ai\/labels\/(\d+)\/false-positive$/)
  if (fpMatch && method === 'put') {
    const err = requireLogin(auth)
    if (err) return err
    const l = mockAiLabels.find((x) => x.labelId === Number(fpMatch[1]))
    if (!l) return fail(10004, '记录不存在')
    l.isFalsePositive = body.falsePositive
    return ok(null)
  }
  if (url === '/ai/config' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    return ok({ ...mockAiConfig })
  }
  if (url === '/ai/config' && method === 'put') {
    const err = requireLogin(auth)
    if (err) return err
    Object.assign(mockAiConfig, body)
    return ok(null)
  }

  // ===== 用户管理(3.11.1/3.11.2) =====
  if (url === '/admin/users' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    let list = mockUsers
    if (params.phone) list = list.filter((u) => u.phone === params.phone)
    if (params.status) list = list.filter((u) => u.status === params.status)
    if (params.role) list = list.filter((u) => u.role === params.role)
    const pageNum = Math.max(Number(params.page) || 1, 1)
    const pageSize = Math.min(Number(params.size) || 20, 100)
    const start = (pageNum - 1) * pageSize
    return ok({ list: list.slice(start, start + pageSize), total: list.length, page: pageNum, size: pageSize })
  }
  const userStatusMatch = url.match(/^\/admin\/users\/(\d+)\/status$/)
  if (userStatusMatch && method === 'put') {
    const err = requireLogin(auth)
    if (err) return err
    const u = mockUsers.find((x) => x.userId === Number(userStatusMatch[1]))
    if (!u) return fail(10004, '用户不存在')
    if (u.role === 'admin') return fail(10003, '不允许处置管理员账号')
    if (!body.reason) return fail(10001, '处置原因必填')
    if ((body.status === 'muted' || body.status === 'banned') && body.banDays == null) return fail(10001, '请填写禁言天数')
    u.status = body.status
    u.banUntil = body.status === 'muted' || body.status === 'banned' ? iso((body.banDays || 0) * 86400000) : null
    u.banReason = body.reason
    return ok({ userId: u.userId, status: u.status, banUntil: u.banUntil })
  }

  // ===== 参数(3.11.4/3.11.5) =====
  if (url === '/admin/params' && method === 'get') {
    const err = requireLogin(auth)
    if (err) return err
    return ok({ ...mockParams })
  }
  if (url === '/admin/params' && method === 'put') {
    const err = requireLogin(auth)
    if (err) return err
    Object.assign(mockParams, body)
    return ok(null)
  }

  return fail(10004, '资源不存在')
}
