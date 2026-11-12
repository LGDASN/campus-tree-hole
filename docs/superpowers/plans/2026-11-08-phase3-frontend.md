# 阶段三前端 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 完成阶段三前端(发帖→首页→详情→评论→点赞收藏→我的三页),达成文档阶段三验收,全部提交在 `frontend` 分支。

**Architecture:** 在既有 Vue 3 + Element Plus + Pinia 工程内:先以 TDD 修正 api 契约并建零依赖 Mock 数据层(axios adapter),再实现纯函数工具与游标分页 composable,最后自底向上重写组件与页面;真实后端就绪后以 `VITE_USE_MOCK=false` 一键切回。

**Tech Stack:** Vue 3.4 / Vite 5 / Element Plus 2.8 / Pinia 2 / vitest(已装)。

**Spec:** `docs/superpowers/specs/2026-11-08-phase3-frontend-design.md`

## Global Constraints

- 只动 `frontend/` 下文件;**不改后端任何代码,不改已有计划/阶段二产物**(api/post.js 的 toggle 修正是本阶段计划明示的契约修正,测试先行)。
- 请求一律走 `utils/request.js` 实例;错误码文案直读后端 `message`(NFR-U-004)。
- 零新增运行时依赖(mock 用 axios adapter,不加 MSW)。
- 样式用主题 CSS 变量与既有 class 惯例(`.content`/`.detail-card`/`tap-target`);触控区 ≥44px(NFR-U-002)。
- 枚举码值已与后端逐字一致(`stores/dict.js` 的 `emotionTags`),不改动。
- **AI 回复必须渲染 `aiDisclosureText`**(FR-AI-005,法定义务)。
- TTL ≤24h 必须二次确认(BR-013);游客列表请求必须带 `school`(3.4.4)。
- 每次提交:`feat:` + 中文简述,`frontend` 分支。

## Review Focus

1. **游客未选学校就加载列表** → 后端 `10001`,首页报错。→ Task 2 单测 `guestSchool.js`,Task 4 加载前守卫。
2. **TTL ≤24h 漏二次确认** → 用户误选短 TTL。→ Task 2 单测 `ttlNeedsConfirm`,Task 5 确认弹窗。
3. **AI 回复漏渲染标识** → 法定义务违规。→ Task 6 详情页渲染 `aiDisclosureText`,Task 9 走查清单点名。
4. **上滑加载竞态**(loadMore 未结束再次触发)→ 重复请求/漏项。→ Task 2 单测:loadingMore 期间重复调用只发一次请求。
5. **我的评论点击已销毁帖子** → 跳到 20002 页。→ Task 2 单测 `isPostGone`,Task 8 置灰禁用跳转。
6. **生产构建误含 mock** → 答辩现场演示被 mock 数据污染。→ Task 1 接线条件 `import.meta.env.DEV`(仅显式 `VITE_USE_MOCK=true` 的构建才含),Task 9 构建产物检查。
7. **点赞/收藏漏传 `cancel`** → 取消操作无效。→ Task 1 单测断言请求体 `{cancel}`。

---

### Task 1: api 契约修正 + Mock 基建

**Files:**
- Modify: `frontend/src/api/post.js`、`frontend/src/api/post.test.js`(toggle 契约)
- Create: `frontend/src/mock/helpers.js`、`frontend/src/mock/db.js`、`frontend/src/mock/adapter.js`
- Test: `frontend/src/mock/helpers.test.js`
- Modify: `frontend/src/utils/request.js`(挂 adapter)

**Interfaces:**
- Consumes: 无(计划内第一个任务)。
- Produces:
  - `toggleLike(postId, cancel = false)` / `toggleFavorite(postId, cancel = false)`(契约 3.5.4/3.5.5)
  - `paginateByIdDesc(list, cursor, size)` → `{ list, nextCursor, hasMore }`(游标 = 上页最后一条的 id)
  - `filterPosts(posts, { emotionTag, keyword, school })` → 过滤后的列表
  - `mockAdapter`(axios adapter,挂 `request.defaults.adapter`)

- [ ] **Step 1: 修正 post.test.js 的 toggle 断言(测试先行)**

`frontend/src/api/post.test.js` 中替换两条用例:

```js
  it('toggleLike 默认点赞、cancel=true 取消(契约 3.5.4 带 {cancel} 请求体)', async () => {
    await toggleLike(7)
    expect(request.post).toHaveBeenCalledWith('/posts/7/like', { cancel: false })
    await toggleLike(7, true)
    expect(request.post).toHaveBeenCalledWith('/posts/7/like', { cancel: true })
  })

  it('toggleFavorite 默认收藏、cancel=true 取消(契约 3.5.5)', async () => {
    await toggleFavorite(7)
    expect(request.post).toHaveBeenCalledWith('/posts/7/favorite', { cancel: false })
    await toggleFavorite(7, true)
    expect(request.post).toHaveBeenCalledWith('/posts/7/favorite', { cancel: true })
  })
```

- [ ] **Step 2: 运行测试确认失败**

Run: `cd frontend && npx vitest run src/api/post.test.js`
Expected: FAIL(现实现传无请求体)。

- [ ] **Step 3: 修正 api/post.js**

```js
export function toggleLike(postId, cancel = false) {
  return request.post(`/posts/${postId}/like`, { cancel })
}

export function toggleFavorite(postId, cancel = false) {
  return request.post(`/posts/${postId}/favorite`, { cancel })
}
```

- [ ] **Step 4: 运行确认通过**

Run: `cd frontend && npx vitest run src/api/post.test.js`
Expected: PASS。

- [ ] **Step 5: 写 mock 纯函数失败测试**

`frontend/src/mock/helpers.test.js`:

```js
import { describe, expect, it } from 'vitest'
import { filterPosts, paginateByIdDesc } from './helpers'

const posts = [
  { postId: 5, content: '期末周好累', emotionTag: 'anxious', school: '演示大学' },
  { postId: 4, content: '图书馆几点关门', emotionTag: 'help', school: '演示大学' },
  { postId: 3, content: '今天食堂真好吃', emotionTag: 'happy', school: '其他大学' },
  { postId: 2, content: '有人一起自习吗', emotionTag: 'none', school: '演示大学' },
  { postId: 1, content: '又是焦虑的一天', emotionTag: 'anxious', school: '演示大学' },
]

describe('mock/helpers', () => {
  it('paginateByIdDesc 按 id 倒序、游标续页、hasMore 判断正确', () => {
    const p1 = paginateByIdDesc(posts, null, 2)
    expect(p1.list.map((p) => p.postId)).toEqual([5, 4])
    expect(p1.hasMore).toBe(true)
    expect(p1.nextCursor).toBe(4)

    const p2 = paginateByIdDesc(posts, 4, 2)
    expect(p2.list.map((p) => p.postId)).toEqual([3, 2])
    expect(p2.nextCursor).toBe(2)

    const p3 = paginateByIdDesc(posts, 2, 2)
    expect(p3.list.map((p) => p.postId)).toEqual([1])
    expect(p3.hasMore).toBe(false)
  })

  it('filterPosts 学校围墙 + 情绪标签 + 关键词', () => {
    const bySchool = filterPosts(posts, { school: '演示大学' })
    expect(bySchool.map((p) => p.postId)).toEqual([5, 4, 2, 1])

    const byEmotion = filterPosts(posts, { school: '演示大学', emotionTag: 'anxious' })
    expect(byEmotion.map((p) => p.postId)).toEqual([5, 1])

    const byKeyword = filterPosts(posts, { school: '演示大学', keyword: '食堂' })
    expect(byKeyword.map((p) => p.postId)).toEqual([3])
  })
})
```

- [ ] **Step 6: 运行确认失败**

Run: `cd frontend && npx vitest run src/mock/helpers.test.js`
Expected: FAIL(模块不存在)。

- [ ] **Step 7: 实现 mock/helpers.js**

```js
// mock 纯函数:分页与过滤语义刻意与真实后端一致(契约 3.4.4 / 3.1.6)

export function paginateByIdDesc(list, cursor, size) {
  const sorted = [...list].sort((a, b) => b.id - a.id)
  const startIdx = cursor == null ? 0 : sorted.findIndex((p) => p.id === cursor) + 1
  if (startIdx < 0) return { list: [], nextCursor: null, hasMore: false }
  const slice = sorted.slice(startIdx, startIdx + size + 1) // 多取一条判 hasMore(与 CursorResult.of 同思路)
  const hasMore = slice.length > size
  const page = slice.slice(0, size)
  return { list: page, nextCursor: hasMore ? page[page.length - 1].id : null, hasMore }
}

export function filterPosts(posts, { emotionTag, keyword, school } = {}) {
  return posts.filter((p) => {
    if (school && p.school !== school) return false
    if (emotionTag && p.emotionTag !== emotionTag) return false
    if (keyword && !(p.content || '').includes(keyword)) return false
    return true
  })
}
```

- [ ] **Step 8: 实现 mock/db.js(内存数据)**

```js
// mock 内存数据库 —— 仅开发演示用(文档 4.3「后端未就绪时前端先写 Mock」)。
// 刷新页面即重置;状态与契约字段刻意一致(3.4.4 / 3.4.5 / 3.5.x / 3.1.6-3.1.8)。

const pad = (n) => String(n).padStart(2, '0')
const iso = (offsetMs) => {
  const d = new Date(Date.now() + offsetMs)
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

export const schools = [
  { id: 1, name: '演示大学', enabled: true, userCount: 12, postCount: 8 },
]

export const me = {
  userId: 1, phone: '138****0001', school: '演示大学', role: 'user', status: 'normal',
  banUntil: null, banReason: null, postCount: 3, commentCount: 2, favoriteCount: 2,
}

const NAMES = ['今晚的橘猫', '午后的海鸥', '雨天的路灯', '困倦的剪影', '热心的玻璃杯', '安静的实验报告', '清晨的慢车', '打盹的台灯']

let seqPost = 200
let seqComment = 600
let seqIdentity = 900

function makePost({ content, emotionTag = 'none', ttl = 86400, mine = false, images = [], status = 'published', likeCount = 0, commentCount = 0, favoriteCount = 0, ageMin = 0, displayName }) {
  seqPost += 1
  const id = seqPost
  return {
    postId: id, id, displayName: displayName || (mine ? '今晚的橘猫' : NAMES[id % NAMES.length]),
    avatarSeed: `seed-${id}`, content, images, emotionTag, ipRegion: '江西', status,
    likeCount, commentCount, favoriteCount,
    liked: false, favorited: false,
    destroyAt: ttl === 0 ? null : iso(ageMin * 60000 + ttl * 1000),
    createdAt: iso(-ageMin * 60000),
    school: '演示大学',
    mine,
  }
}

export const db = {
  posts: [
    makePost({ content: '期末周真的好累,感觉快撑不住了……有人一起加油吗', emotionTag: 'anxious', likeCount: 5, commentCount: 2, favoriteCount: 1, ageMin: 5 }),
    makePost({ content: '今天食堂的糖醋排骨居然没被抢完,开心!', emotionTag: 'happy', ttl: 3600, likeCount: 2, ageMin: 40 }),
    makePost({ content: '图书馆几点关门?在线等', emotionTag: 'help', likeCount: 1, commentCount: 2, ageMin: 70 }),
    makePost({ content: '六级听力真的有人能全对吗,感觉自己在听天书', emotionTag: 'complain', likeCount: 8, commentCount: 3, ageMin: 150 }),
    makePost({ content: '谢谢你,帮我捡到校园卡的陌生人', emotionTag: 'thank', ttl: 604800, likeCount: 15, commentCount: 1, ageMin: 300 }),
    makePost({ content: '深夜赶论文,有没有一起肝的', emotionTag: 'slack', ttl: 0, likeCount: 3, ageMin: 600 }),
    makePost({ content: '今天的实验报告写得我想哭', emotionTag: 'sad', likeCount: 4, commentCount: 1, ageMin: 800 }),
    makePost({ content: '表白墙的这位同学,我也喜欢你很久了', emotionTag: 'confess', ttl: 21600, likeCount: 20, commentCount: 5, ageMin: 1000 }),
    makePost({ content: '这是我的第一条树洞(我的帖子)', emotionTag: 'none', mine: true, ageMin: 30 }),
    makePost({ content: '考试周求组队复习(我的帖子)', emotionTag: 'anxious', mine: true, likeCount: 1, ageMin: 200 }),
    makePost({ content: '这条待审中(我的帖子)', emotionTag: 'none', mine: true, status: 'pending', ageMin: 10 }),
  ],
  comments: [
    // { commentId, postId, parentId, displayName, avatarSeed, content, isAuthor, likeCount, status, mine, createdAt }
    { commentId: 601, postId: 201, parentId: null, displayName: '午后的海鸥', avatarSeed: 'gull-1', content: '抱抱,期末周大家都这样,撑过去就好了 💪', isAuthor: false, likeCount: 2, status: 'published', mine: false, createdAt: iso(-200000) },
    { commentId: 602, postId: 201, parentId: null, displayName: '雨天的路灯', avatarSeed: 'lamp-2', content: '一起加油!', isAuthor: false, likeCount: 0, status: 'published', mine: false, createdAt: iso(-160000) },
    { commentId: 603, postId: 201, parentId: 601, displayName: '今晚的橘猫', avatarSeed: 'cat-1', content: '回复 @午后的海鸥:谢谢你,有被安慰到', isAuthor: true, likeCount: 0, status: 'published', mine: true, createdAt: iso(-120000) },
    { commentId: 604, postId: 201, parentId: 601, displayName: '困倦的剪影', avatarSeed: 'shadow-3', content: '回复 @午后的海鸥:+1', isAuthor: false, likeCount: 0, status: 'published', mine: false, createdAt: iso(-80000) },
    { commentId: 605, postId: 201, parentId: 601, displayName: '热心的玻璃杯', avatarSeed: 'cup-4', content: '回复 @午后的海鸥:这条要展开更多才看得到', isAuthor: false, likeCount: 0, status: 'published', mine: false, createdAt: iso(-40000) },
    { commentId: 606, postId: 203, parentId: null, displayName: '安静的实验报告', avatarSeed: 'report-5', content: '一般 22:30 闭馆,考试周 23:00', isAuthor: false, likeCount: 3, status: 'published', mine: false, createdAt: iso(-3600000) },
    { commentId: 607, postId: 203, parentId: null, displayName: '今晚的橘猫', avatarSeed: 'cat-1', content: '谢谢!', isAuthor: true, likeCount: 0, status: 'published', mine: true, createdAt: iso(-3400000) },
    { commentId: 608, postId: 209, parentId: null, displayName: '打盹的台灯', avatarSeed: 'lamp-6', content: '我的评论示例(带帖子摘要)', isAuthor: false, likeCount: 0, status: 'published', mine: true, createdAt: iso(-5000000) },
  ],
  likes: new Set(),   // 存 postId 字符串,当前 mock 用户的状态
  favorites: new Set(),
  nextPostId: () => { seqPost += 1; return seqPost },
  nextCommentId: () => { seqComment += 1; return seqComment },
  nextIdentityId: () => { seqIdentity += 1; return seqIdentity },
}

export const identityNames = ['云端的鲸鱼', '深夜的纸飞机', '慢半拍的闹钟', '窗边的绿萝', '发呆的日历']
```

- [ ] **Step 9: 实现 mock/adapter.js 与 request.js 接线**

`frontend/src/mock/adapter.js`(完整路由表,含阶段二端点保证全站可用):

```js
// 自定义 axios adapter:按接口文档契约返回 {code, message, data},只用于开发演示。
// 真实后端就绪后设 VITE_USE_MOCK=false 即切回(见 request.js)。
import { db, identityNames, me, schools } from './db'
import { filterPosts, paginateByIdDesc } from './helpers'

const delay = (ms = 120) => new Promise((r) => setTimeout(r, ms))
const ok = (data) => ({ status: 200, statusText: 'OK', headers: {}, config: {}, data: { code: 0, message: 'success', data } })
const fail = (code, message) => ({ status: 200, statusText: 'OK', headers: {}, config: {}, data: { code, message, data: null } })

const DATA_URI = 'data:image/svg+xml;utf8,' + encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="400" height="300"><rect width="400" height="300" fill="#4f5b93"/><circle cx="200" cy="150" r="60" fill="#8b9dc3"/></svg>')

function requireLogin(auth) {
  if (!auth || !auth.includes('mock-token')) return fail(10002, '登录已过期,请重新登录')
  return null
}

function identityFor(seedName) {
  return { anonymousIdentityId: db.nextIdentityId(), displayName: seedName, avatarSeed: `seed-${Math.floor(Math.random() * 999)}`, scope: 'post', expireAt: null }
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
  if (body && !(body instanceof FormData) && typeof body === 'string') { try { body = JSON.parse(body) } catch { body = {} } }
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
    const err = requireLogin(auth); if (err) return err
    return ok({ ...me })
  }
  if (url === '/user/privacy' && method === 'put') { const err = requireLogin(auth); if (err) return err; return ok(null) }
  if (url === '/user/posts' && method === 'get') {
    const err = requireLogin(auth); if (err) return err
    let mine = db.posts.filter((p) => p.mine)
    if (params.status) mine = mine.filter((p) => p.status === params.status)
    const page = paginateByIdDesc(mine, cursor, size)
    const list = page.list.map((p) => ({ postId: p.postId, displayName: p.displayName, content: p.content, emotionTag: p.emotionTag, status: p.status, imageCount: p.images.length, likeCount: p.likeCount, commentCount: p.commentCount, favoriteCount: p.favoriteCount, destroyAt: p.destroyAt, createdAt: p.createdAt }))
    return ok({ list, nextCursor: page.nextCursor, hasMore: page.hasMore })
  }
  if (url === '/user/comments' && method === 'get') {
    const err = requireLogin(auth); if (err) return err
    const mineComments = db.comments.filter((c) => c.mine)
    const page = paginateByIdDesc(mineComments, cursor, size)
    const list = page.list.map((c) => {
      const post = db.posts.find((p) => p.postId === c.postId)
      return { commentId: c.commentId, content: c.content, displayName: c.displayName, status: c.status, createdAt: c.createdAt, post: { postId: c.postId, contentSnippet: (post?.content || '').slice(0, 30), status: post?.status || 'destroyed' } }
    })
    return ok({ list, nextCursor: page.nextCursor, hasMore: page.hasMore })
  }
  if (url === '/user/favorites' && method === 'get') {
    const err = requireLogin(auth); if (err) return err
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
  if (url === '/anonymous/identity' && method === 'get') { const err = requireLogin(auth); if (err) return err; return ok(identityFor(identityNames[Math.floor(Math.random() * identityNames.length)])) }
  if (url === '/anonymous/identity/regenerate' && method === 'post') {
    const err = requireLogin(auth); if (err) return err
    let name = identityNames[Math.floor(Math.random() * identityNames.length)]
    let guard = 0
    while (name === body.exclude && guard++ < 10) name = identityNames[Math.floor(Math.random() * identityNames.length)]
    return ok(identityFor(name))
  }

  // ===== 上传 =====
  if (url === '/upload/image' && method === 'post') {
    const err = requireLogin(auth); if (err) return err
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
    const err = requireLogin(auth); if (err) return err
    const content = (body.content || '').trim()
    if (!content || content.length > 2000) return fail(10001, '正文须为 1-2000 字')
    if (content.includes('违规')) return fail(10001, '内容包含违规信息,请修改后重试')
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
    const aiReply = post.emotionTag === 'anxious' && post.commentCount > 0
      ? { replyId: 7, content: '看到你的分享了,期末确实很累,记得给自己留点休息时间。需要的话,学校的心理中心随时欢迎你。', isAiGenerated: true, aiDisclosureText: '本回复由 AI 生成' }
      : null
    return ok({ ...post, liked: db.likes.has(String(post.postId)), favorited: db.favorites.has(String(post.postId)), isAuthor: post.mine, aiReply })
  }
  if (postMatch && method === 'delete') { return ok(null) }
  if (postMatch && method === 'put') { return ok({ postId: Number(postMatch[1]), status: 'published' }) }

  // ===== 评论与互动 =====
  const likeMatch = url.match(/^\/posts\/(\d+)\/like$/)
  if (likeMatch && method === 'post') {
    const err = requireLogin(auth); if (err) return err
    const post = db.posts.find((p) => p.postId === Number(likeMatch[1]))
    if (!post) return fail(10004, '帖子不存在')
    const key = likeMatch[1]
    if (body.cancel) db.likes.delete(key); else db.likes.add(key)
    const liked = db.likes.has(key)
    return ok({ liked, likeCount: post.likeCount + (liked ? 0 : 0) })
  }
  const favMatch = url.match(/^\/posts\/(\d+)\/favorite$/)
  if (favMatch && method === 'post') {
    const err = requireLogin(auth); if (err) return err
    const post = db.posts.find((p) => p.postId === Number(favMatch[1]))
    if (!post) return fail(10004, '帖子不存在')
    const key = favMatch[1]
    if (body.cancel) db.favorites.delete(key); else db.favorites.add(key)
    return ok({ favorited: db.favorites.has(key), favoriteCount: post.favoriteCount })
  }
  const commentsMatch = url.match(/^\/posts\/(\d+)\/comments$/)
  if (commentsMatch && method === 'get') {
    const postId = Number(commentsMatch[1])
    const post = db.posts.find((p) => p.postId === postId)
    if (!post) return fail(10004, '帖子不存在')
    const all = db.comments.filter((c) => c.postId === postId && c.status !== 'deleted')
    if (params.parentId) {
      const page = paginateByIdDesc(all.filter((c) => c.parentId === Number(params.parentId)), cursor, size)
      const list = page.list.map((c) => ({ commentId: c.commentId, displayName: c.displayName, avatarSeed: c.avatarSeed, content: c.content, replyToName: null, likeCount: c.likeCount, createdAt: c.createdAt, replies: [], isAuthor: c.isAuthor, status: c.status }))
      return ok({ list: list.reverse(), nextCursor: page.nextCursor, hasMore: page.hasMore })
    }
    const parents = all.filter((c) => !c.parentId)
    const page = paginateByIdDesc(parents, cursor, size)
    const list = page.list.map((c) => ({
      commentId: c.commentId, displayName: c.displayName, avatarSeed: c.avatarSeed,
      content: c.content, isAuthor: c.isAuthor, likeCount: c.likeCount, createdAt: c.createdAt, status: c.status,
      replies: all.filter((r) => r.parentId === c.commentId).slice(0, 3).map((r) => ({ commentId: r.commentId, displayName: r.displayName, avatarSeed: r.avatarSeed, content: r.content, replyToName: null, likeCount: r.likeCount, createdAt: r.createdAt, replies: [], isAuthor: r.isAuthor, status: r.status })),
    }))
    return ok({ list: list.reverse(), nextCursor: page.nextCursor, hasMore: page.hasMore })
  }
  if (commentsMatch && method === 'post') {
    const err = requireLogin(auth); if (err) return err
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
    db.comments.push({ commentId: id, postId, parentId: body.parentId || null, displayName: '今晚的橘猫', avatarSeed: 'cat-1', content, isAuthor: post.mine, likeCount: 0, status: pending ? 'pending' : 'published', mine: true, createdAt: iso(0) })
    return ok({ commentId: id, displayName: '今晚的橘猫', status: pending ? 'pending' : 'published', createdAt: iso(0) })
  }
  const commentMatch = url.match(/^\/comments\/(\d+)$/)
  if (commentMatch && method === 'delete') { return ok(null) }

  return fail(10004, '资源不存在')
}
```

`frontend/src/utils/request.js` 末尾(在 `export default request` 之前)接线:

```js
// mock 数据层(文档 4.3「后端未就绪时前端先写 Mock」):
// dev 默认开启,设 VITE_USE_MOCK=false 切回真实后端;生产构建仅在显式 VITE_USE_MOCK=true 时包含
if (import.meta.env.DEV && import.meta.env.VITE_USE_MOCK !== 'false') {
  const { mockAdapter } = await import('../mock/adapter')
  request.defaults.adapter = mockAdapter
}
```

- [ ] **Step 10: 全量测试 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿;build 成功。

- [ ] **Step 11: 提交**

```bash
git add frontend/src/api/post.js frontend/src/api/post.test.js frontend/src/mock/ frontend/src/utils/request.js
git commit -m "feat: mock 数据层(axios adapter)+ like/favorite 契约修正(阶段三任务 1)"
```

---

### Task 2: 纯函数工具 + 分页 composable

**Files:**
- Create: `frontend/src/utils/timeAgo.js`、`frontend/src/utils/avatar.js`、`frontend/src/utils/ttlOptions.js`、`frontend/src/utils/guestSchool.js`、`frontend/src/utils/postStatus.js`、`frontend/src/composables/useCursorList.js`
- Test: 同名 `.test.js` 六个

**Interfaces:**
- Consumes: 无。
- Produces: `timeAgo(iso, now)`、`ttlLabel(destroyAt, now)`、`avatarColor(seed)`、`TTL_OPTIONS` / `DEFAULT_TTL` / `ttlNeedsConfirm(ttl)` / `ttlLabelOf(value)`、`getGuestSchool()` / `saveGuestSchool(name)`、`isPostGone(status)`、`useCursorList(fetcher, {size})`。

- [ ] **Step 1: 写全部失败测试**

```js
// timeAgo.test.js
import { describe, expect, it } from 'vitest'
import { timeAgo, ttlLabel } from './timeAgo'

const NOW = new Date('2026-11-08T12:00:00').getTime()

describe('utils/timeAgo', () => {
  it('1 分钟内为「刚刚」,分钟/小时/天逐级', () => {
    expect(timeAgo('2026-11-08T11:59:30', NOW)).toBe('刚刚')
    expect(timeAgo('2026-11-08T11:57:00', NOW)).toBe('3 分钟前')
    expect(timeAgo('2026-11-08T09:00:00', NOW)).toBe('3 小时前')
    expect(timeAgo('2026-11-06T12:00:00', NOW)).toBe('2 天前')
  })
  it('超 7 天显示日期,非法输入返回空串', () => {
    expect(timeAgo('2026-10-01T12:00:00', NOW)).toBe('2026-10-01')
    expect(timeAgo(null, NOW)).toBe('')
    expect(timeAgo('bad', NOW)).toBe('')
  })
  it('ttlLabel:null 为永久保留,按小时,过期已销毁', () => {
    expect(ttlLabel(null, NOW)).toBe('永久保留')
    expect(ttlLabel('2026-11-08T18:00:00', NOW)).toBe('6 小时后销毁')
    expect(ttlLabel('2026-11-08T12:30:00', NOW)).toBe('1 小时内销毁')
    expect(ttlLabel('2026-11-08T10:00:00', NOW)).toBe('已销毁')
  })
})
```

```js
// avatar.test.js
import { describe, expect, it } from 'vitest'
import { avatarColor } from './avatar'

describe('utils/avatar', () => {
  it('同一种子颜色稳定,不同种子尽量分散,格式为 #rrggbb', () => {
    expect(avatarColor('seed-1')).toBe(avatarColor('seed-1'))
    expect(avatarColor('seed-1')).toMatch(/^#[0-9a-f]{6}$/)
  })
  it('空种子返回兜底色', () => {
    expect(avatarColor(null)).toMatch(/^#[0-9a-f]{6}$/)
  })
})
```

```js
// ttlOptions.test.js
import { describe, expect, it } from 'vitest'
import { DEFAULT_TTL, TTL_OPTIONS, ttlLabelOf, ttlNeedsConfirm } from './ttlOptions'

describe('utils/ttlOptions', () => {
  it('五档取值与契约一致(秒)', () => {
    expect(TTL_OPTIONS.map((o) => o.value)).toEqual([3600, 21600, 86400, 604800, 0])
  })
  it('≤24h 需二次确认(BR-013),7 天与永久不需要', () => {
    expect(ttlNeedsConfirm(3600)).toBe(true)
    expect(ttlNeedsConfirm(86400)).toBe(true)
    expect(ttlNeedsConfirm(604800)).toBe(false)
    expect(ttlNeedsConfirm(0)).toBe(false)
  })
  it('label 映射与默认值', () => {
    expect(ttlLabelOf(86400)).toBe('24 小时')
    expect(DEFAULT_TTL).toBe(86400)
  })
})
```

```js
// guestSchool.test.js
import { beforeEach, describe, expect, it } from 'vitest'
import { getGuestSchool, saveGuestSchool } from './guestSchool'

const ls = new Map()
beforeEach(() => {
  ls.clear()
  globalThis.localStorage = { getItem: (k) => (ls.has(k) ? ls.get(k) : null), setItem: (k, v) => ls.set(k, String(v)), removeItem: (k) => ls.delete(k) }
})

describe('utils/guestSchool', () => {
  it('无缓存返回 null,保存后可读回', () => {
    expect(getGuestSchool()).toBe(null)
    saveGuestSchool('演示大学')
    expect(getGuestSchool()).toBe('演示大学')
  })
})
```

```js
// postStatus.test.js
import { describe, expect, it } from 'vitest'
import { isPostGone } from './postStatus'

describe('utils/postStatus', () => {
  it('destroyed/deleted 视为已失效(我的评论置灰)', () => {
    expect(isPostGone('destroyed')).toBe(true)
    expect(isPostGone('deleted')).toBe(true)
    expect(isPostGone('published')).toBe(false)
    expect(isPostGone('blocked')).toBe(false)
    expect(isPostGone(null)).toBe(false)
  })
})
```

```js
// useCursorList.test.js
import { describe, expect, it, vi } from 'vitest'
import { useCursorList } from './useCursorList'

// 纯逻辑测试:注入 fetcher,不 mount 组件(vue ref 在 node 环境可直接用)
describe('composables/useCursorList', () => {
  it('reset 加载第一页,loadMore 续页,游标正确传递', async () => {
    const fetcher = vi.fn()
      .mockResolvedValueOnce({ list: [1, 2], nextCursor: 2, hasMore: true })
      .mockResolvedValueOnce({ list: [3], nextCursor: null, hasMore: false })
    const p = useCursorList(fetcher, { size: 2 })

    await p.reset()
    expect(p.list.value).toEqual([1, 2])
    expect(p.hasMore.value).toBe(true)

    await p.loadMore()
    expect(p.list.value).toEqual([1, 2, 3])
    expect(p.hasMore.value).toBe(false)
    expect(fetcher).toHaveBeenLastCalledWith({ cursor: 2, size: 2 })
  })

  it('loadingMore 期间重复调用 loadMore 只发一次请求(防上滑竞态)', async () => {
    let resolveFetch
    const fetcher = vi.fn(() => new Promise((r) => { resolveFetch = r }))
    const p = useCursorList(fetcher, { size: 2 })
    await p.reset()
    p.hasMore.value = true

    const first = p.loadMore()
    await p.loadMore() // 竞态:未结束时再次触发,应直接 return
    resolveFetch({ list: [], nextCursor: null, hasMore: false })
    await first
    expect(fetcher).toHaveBeenCalledTimes(2) // reset 一次 + loadMore 一次
  })

  it('失败置 error,reset 可恢复', async () => {
    const fetcher = vi.fn()
      .mockRejectedValueOnce(new Error('net'))
      .mockResolvedValueOnce({ list: [9], nextCursor: null, hasMore: false })
    const p = useCursorList(fetcher, { size: 2 })
    await p.reset()
    expect(p.error.value).toBe(true)
    await p.reset()
    expect(p.error.value).toBe(false)
    expect(p.list.value).toEqual([9])
  })
})
```

- [ ] **Step 2: 运行确认全部失败**

Run: `cd frontend && npx vitest run src/utils/ src/composables/`
Expected: 6 个文件全 FAIL(模块不存在)。

- [ ] **Step 3: 实现**

```js
// utils/timeAgo.js
export function timeAgo(iso, now = Date.now()) {
  if (!iso || typeof iso !== 'string') return ''
  const t = new Date(iso).getTime()
  if (Number.isNaN(t)) return ''
  const diff = now - t
  if (diff < 60000) return '刚刚'
  const m = Math.floor(diff / 60000)
  if (m < 60) return `${m} 分钟前`
  const h = Math.floor(m / 60)
  if (h < 24) return `${h} 小时前`
  const d = Math.floor(h / 24)
  if (d < 7) return `${d} 天前`
  return iso.slice(0, 10)
}

export function ttlLabel(destroyAt, now = Date.now()) {
  if (!destroyAt) return '永久保留'
  const t = new Date(destroyAt).getTime()
  if (Number.isNaN(t)) return ''
  const diff = t - now
  if (diff <= 0) return '已销毁'
  const h = Math.floor(diff / 3600000)
  if (h < 1) return '1 小时内销毁'
  return `${h} 小时后销毁`
}
```

```js
// utils/avatar.js
const PALETTE = ['#8b5cf6', '#0ea5e9', '#f59e0b', '#10b981', '#ef4444', '#ec4899', '#6366f1', '#14b8a6']

export function avatarColor(seed) {
  if (!seed) return PALETTE[0]
  let hash = 0
  for (const ch of String(seed)) hash = (hash * 31 + ch.codePointAt(0)) >>> 0
  return PALETTE[hash % PALETTE.length]
}
```

```js
// utils/ttlOptions.js —— 契约 3.4.1:ttl 用秒;BR-013:≤24h 需二次确认
export const TTL_OPTIONS = [
  { value: 3600, label: '1 小时' },
  { value: 21600, label: '6 小时' },
  { value: 86400, label: '24 小时' },
  { value: 604800, label: '7 天' },
  { value: 0, label: '永久' },
]
export const DEFAULT_TTL = 86400
const CONFIRM_MAX = 86400
export function ttlNeedsConfirm(ttl) {
  return ttl > 0 && ttl <= CONFIRM_MAX
}
export function ttlLabelOf(value) {
  return TTL_OPTIONS.find((o) => o.value === value)?.label || `${value} 秒`
}
```

```js
// utils/guestSchool.js —— 3.4.4:游客浏览必须传 school,前端缓存上次选择
const KEY = 'treehole_guest_school'
export function getGuestSchool() {
  return localStorage.getItem(KEY) || null
}
export function saveGuestSchool(name) {
  localStorage.setItem(KEY, name)
}
```

```js
// utils/postStatus.js —— 3.1.7:原帖销毁/删除时评论置灰不可跳转
export function isPostGone(status) {
  return status === 'destroyed' || status === 'deleted'
}
```

```js
// composables/useCursorList.js —— 游标分页 + 上滑加载公共逻辑
import { ref } from 'vue'

export function useCursorList(fetcher, { size = 10 } = {}) {
  const list = ref([])
  const loading = ref(false)
  const loadingMore = ref(false)
  const hasMore = ref(false)
  const cursor = ref(null)
  const error = ref(false)

  async function reset() {
    loading.value = true
    error.value = false
    try {
      const res = await fetcher({ cursor: null, size })
      list.value = res.list || []
      cursor.value = res.nextCursor ?? null
      hasMore.value = !!res.hasMore
    } catch {
      error.value = true
    } finally {
      loading.value = false
    }
  }

  async function loadMore() {
    if (loadingMore.value || !hasMore.value || loading.value) return
    loadingMore.value = true
    try {
      const res = await fetcher({ cursor: cursor.value, size })
      list.value = [...list.value, ...(res.list || [])]
      cursor.value = res.nextCursor ?? null
      hasMore.value = !!res.hasMore
    } catch {
      // 保持现状,下次上滑重试
    } finally {
      loadingMore.value = false
    }
  }

  return { list, loading, loadingMore, hasMore, error, reset, loadMore }
}
```

- [ ] **Step 4: 运行确认通过**

Run: `cd frontend && npm test`
Expected: 全绿。

- [ ] **Step 5: 提交**

```bash
git add frontend/src/utils/ frontend/src/composables/
git commit -m "feat: 时间/TTL/头像/游客学校纯函数 + 游标分页 composable(阶段三任务 2)"
```

---

### Task 3: PostCard 组件重写

**Files:**
- Modify: `frontend/src/components/PostCard.vue`(104 行静态组件 → 契约字段卡片)

**Interfaces:**
- Consumes: `avatarColor(seed)`、`ttlLabel(destroyAt)`、`timeAgo(createdAt)`(Task 2)、`emotionTags`(既有 `stores/dict.js`)。
- Produces: 组件 props `{ post }`(3.4.4 卡片字段;`imageCount` 可选,3.1.6 用)。

- [ ] **Step 1: 重写组件**

`frontend/src/components/PostCard.vue`(整卡 `router-link to="/posts/{postId}"`,字段按契约):

```vue
<template>
  <router-link :to="`/posts/${post.postId}`" class="post-card tap-target">
    <div class="card-head">
      <span class="card-avatar" :style="{ background: avatarColor(post.avatarSeed || post.displayName) }">
        {{ (post.displayName || '匿')[0] }}
      </span>
      <span class="card-name">{{ post.displayName }}</span>
      <el-tag v-if="emotionLabel" size="small" round class="card-emotion">{{ emotionLabel }}</el-tag>
      <span v-if="post.ipRegion" class="card-region">{{ post.ipRegion }}</span>
    </div>
    <p class="card-content">{{ post.content }}</p>
    <div v-if="(post.images && post.images.length) || post.imageCount" class="card-images">
      <template v-if="post.images && post.images.length">
        <img v-for="(img, i) in post.images.slice(0, 3)" :key="i" :src="img" class="card-img" :alt="`图片 ${i + 1}`" />
        <span v-if="post.images.length > 3" class="card-more">{{ post.images.length }} 张</span>
      </template>
      <span v-else class="card-img-placeholder">🖼 {{ post.imageCount }} 张图片</span>
    </div>
    <div class="card-foot">
      <span class="foot-item">{{ post.likeCount }} 赞</span>
      <span class="foot-item">{{ post.commentCount }} 评论</span>
      <span class="foot-item">{{ post.favoriteCount }} 收藏</span>
      <span class="foot-time">{{ timeAgo(post.createdAt) }}</span>
      <span class="foot-ttl">{{ ttlLabel(post.destroyAt) }}</span>
    </div>
  </router-link>
</template>

<script setup>
import { computed } from 'vue'
import { avatarColor } from '@/utils/avatar'
import { ttlLabel, timeAgo } from '@/utils/timeAgo'
import { emotionTags } from '@/stores/dict'

const props = defineProps({
  post: { type: Object, required: true }, // 3.4.4 卡片字段;3.1.6 时无 images 有 imageCount
})

const emotionLabel = computed(() => emotionTags.find((t) => t.value === props.post.emotionTag && t.value !== 'none')?.label || '')
</script>
```

样式:沿用现有 `PostCard.vue` 的卡片风格(玻璃拟态 + 主题变量),补充 `.card-head/.card-content/.card-images/.card-img(56px 圆角)/.card-foot`。

- [ ] **Step 2: 构建**

Run: `cd frontend && npm run build`
Expected: 成功。

- [ ] **Step 3: 提交**

```bash
git add frontend/src/components/PostCard.vue
git commit -m "feat: PostCard 按契约字段重写(阶段三任务 4)"
```

---

### Task 4: 首页信息流 + 搜索入口

**Files:**
- Modify: `frontend/src/views/home/Home.vue`(静态 demo → 真接口)
- Modify: `frontend/src/layouts/UserLayout.vue`(顶栏搜索框接入)

**Interfaces:**
- Consumes: `getPosts(params)` / `searchPosts(params)`(既有 api/post.js)、`useCursorList`(Task 2)、`getGuestSchool/saveGuestSchool`(Task 2)、`getSchools()`(Task 1 阶段二)、`PostCard`(Task 3)、`EmptyState`(既有)。
- Produces: 无。

- [ ] **Step 1: 重写 Home.vue**

`<script setup>`(核心逻辑,模板见下):

```js
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { getPosts, searchPosts } from '@/api/post'
import { getSchools } from '@/api/school'
import { useUserStore } from '@/stores/user'
import { useCursorList } from '@/composables/useCursorList'
import { getGuestSchool, saveGuestSchool } from '@/utils/guestSchool'
import PostCard from '@/components/PostCard.vue'
import EmptyState from '@/components/EmptyState.vue'
import { emotionTags } from '@/stores/dict'

const route = useRoute()
const userStore = useUserStore()

const activeTag = ref('')
const keyword = computed(() => (route.query.keyword || '').trim())

// —— 学校(3.4.4:游客必须传 school) ——
const school = computed(() => userStore.school || getGuestSchool() || '')
const schoolPickerVisible = ref(false)
const schools = ref([])

const fetcher = ({ cursor, size }) => {
  const params = { school: school.value, emotionTag: activeTag.value || undefined, cursor, size }
  return keyword.value ? searchPosts({ ...params, keyword: keyword.value }) : getPosts(params)
}
const feed = useCursorList(fetcher, { size: 10 })

const sentinel = ref(null)
let observer = null

function ensureSchool() {
  if (school.value) return true
  schoolPickerVisible.value = true
  return false
}

async function openSchoolPicker() {
  schoolPickerVisible.value = true
  if (!schools.value.length) schools.value = await getSchools()
}

async function chooseSchool(name) {
  saveGuestSchool(name)
  schoolPickerVisible.value = false
  await feed.reset()
}

onMounted(async () => {
  if (ensureSchool()) await feed.reset()
  observer = new IntersectionObserver((entries) => {
    if (entries[0].isIntersecting) feed.loadMore()
  }, { rootMargin: '200px' })
  if (sentinel.value) observer.observe(sentinel.value)
})

onBeforeUnmount(() => observer?.disconnect())

watch(keyword, async () => { await feed.reset() })
watch(activeTag, async () => { await feed.reset() })
```

模板结构:

- 情绪标签行(沿用现有 `tag-row` 样式,`activeTag` 点击切换)。
- `feed.loading` → 骨架/`v-loading`;`feed.error` → 失败重试按钮(调 `feed.reset`);`feed.list` 空 → `<EmptyState description="还没有树洞,来发第一条吧" />`。
- `<PostCard v-for="post in feed.list" :key="post.postId" :post="post" />`
- 底部哨兵 `<div ref="sentinel" class="feed-sentinel">{{ feed.hasMore ? (feed.loadingMore ? '加载中…' : '上滑加载更多') : '没有更多了' }}</div>`
- 学校选择 `el-dialog`(未登录且无缓存时):「游客浏览需先选择学校」+ `el-select`/列表 + 确定按钮调 `chooseSchool`。

- [ ] **Step 2: UserLayout 搜索框接入**

`frontend/src/layouts/UserLayout.vue`:
- 顶栏 `el-input` 加 `v-model="searchText"` + `@keyup.enter="doSearch"`:

```js
const searchText = ref('')
function doSearch() {
  const kw = searchText.value.trim()
  if (!kw) return
  router.push({ path: '/home', query: { keyword: kw } })
}
```

(输入框提示文案改为「搜索树洞,回车搜索」;`script setup` 加 `import { ref } from 'vue'`)

- [ ] **Step 3: 构建**

Run: `cd frontend && npm run build`
Expected: 成功。

- [ ] **Step 4: 提交**

```bash
git add frontend/src/views/home/Home.vue frontend/src/layouts/UserLayout.vue
git commit -m "feat: 首页信息流接真接口 + 游客学校选择 + 搜索入口(阶段三任务 1)"
```

---

### Task 5: TTL/情绪选择器 + 发布页完成

**Files:**
- Create: `frontend/src/components/TtlPicker.vue`、`frontend/src/components/EmotionTagPicker.vue`
- Modify: `frontend/src/views/post/Publish.vue`

**Interfaces:**
- Consumes: `TTL_OPTIONS / ttlNeedsConfirm / DEFAULT_TTL`(Task 2)、`emotionTags`(dict)、`createPost`(api/post.js)、`AnonymousBadge` / `ImageUpload`(阶段二)。
- Produces: `TtlPicker`(props modelValue + emit update:modelValue)、`EmotionTagPicker`(同)。

- [ ] **Step 1: 实现两个选择器**

`frontend/src/components/TtlPicker.vue`:

```vue
<template>
  <div class="ttl-picker">
    <button
      v-for="opt in TTL_OPTIONS"
      :key="opt.value"
      type="button"
      class="ttl-option tap-target"
      :class="{ active: modelValue === opt.value }"
      @click="choose(opt)"
    >
      {{ opt.label }}
    </button>
    <p class="ttl-hint">到期后内容将自动销毁,不可恢复</p>
  </div>
</template>

<script setup>
import { ElMessageBox } from 'element-plus'
import { TTL_OPTIONS, ttlNeedsConfirm } from '@/utils/ttlOptions'

const props = defineProps({ modelValue: { type: Number, default: null } })
const emit = defineEmits(['update:modelValue'])

async function choose(opt) {
  if (ttlNeedsConfirm(opt.value)) {
    // BR-013:≤24h 二次确认,防误选
    try {
      await ElMessageBox.confirm(`内容将在「${opt.label}」后自动销毁,确定吗?`, '定时销毁确认', {
        confirmButtonText: '确定', cancelButtonText: '再想想', type: 'warning',
      })
    } catch { return }
  }
  emit('update:modelValue', opt.value)
}
</script>
```

`frontend/src/components/EmotionTagPicker.vue`:

```vue
<template>
  <div class="emotion-picker">
    <button
      v-for="tag in emotionTags"
      :key="tag.value"
      type="button"
      class="emotion-option tap-target"
      :class="{ active: modelValue === tag.value }"
      @click="emit('update:modelValue', tag.value)"
    >
      {{ tag.label }}
    </button>
  </div>
</template>

<script setup>
import { emotionTags } from '@/stores/dict'
defineProps({ modelValue: { type: String, default: 'none' } })
const emit = defineEmits(['update:modelValue'])
</script>
```

- [ ] **Step 2: 发布页完成提交逻辑**

`frontend/src/views/post/Publish.vue`:
- 移除 TTL/情绪占位文案,接入 `<TtlPicker v-model="ttl" />`、`<EmotionTagPicker v-model="emotionTag" />`。
- `<script setup>` 增加:

```js
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRouter } from 'vue-router'
import { createPost } from '@/api/post'
import { DEFAULT_TTL } from '@/utils/ttlOptions'
import TtlPicker from '@/components/TtlPicker.vue'
import EmotionTagPicker from '@/components/EmotionTagPicker.vue'

const router = useRouter()
const ttl = ref(DEFAULT_TTL)
const emotionTag = ref('none')
const submitting = ref(false)

async function submit() {
  if (!validate()) return
  submitting.value = true
  try {
    // 契约 3.4.1:回传预览身份避免服务端重复生成;images 传 url 数组
    const data = await createPost({
      content: content.value.trim(),
      images: images.value.map((i) => i.url),
      emotionTag: emotionTag.value,
      ttl: ttl.value,
      anonymousIdentityId: identity.value?.anonymousIdentityId ?? undefined,
    })
    if (data.status === 'pending') {
      await ElMessageBox.alert('内容正在审核,通过后自动发布', '已提交', { confirmButtonText: '知道了' })
    } else {
      ElMessage.success('发布成功')
    }
    router.push('/home')
  } finally {
    submitting.value = false
  }
}
```

- 提交按钮:`disabled` 移除,`:loading="submitting"` `@click="submit"`,文案「发布」。
- 页面顶部:非登录时路由守卫已拦(requiresAuth),无需额外处理。

- [ ] **Step 3: 构建**

Run: `cd frontend && npm run build`
Expected: 成功。

- [ ] **Step 4: 提交**

```bash
git add frontend/src/components/TtlPicker.vue frontend/src/components/EmotionTagPicker.vue frontend/src/views/post/Publish.vue
git commit -m "feat: 发布页完成——TTL/情绪选择器 + 提交(阶段三任务 3/6/7)"
```

---

### Task 6: 帖子详情页

**Files:**
- Modify: `frontend/src/views/post/PostDetail.vue`(25 行骨架 → 完整页面)

**Interfaces:**
- Consumes: `getPostDetail(id)`、`toggleLike/toggleFavorite`(Task 1)、`avatarColor/ttlLabel/timeAgo`(Task 2)、`CommentList`(Task 7,任务顺序上详情页引用它,实现时先留空 import 由 Task 7 补齐 → 见 Task 7 说明)。
- Produces: 无。

- [ ] **Step 1: 实现(与 Task 7 的 CommentList 一起构建验证)**

`<script setup>`:

```js
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getPostDetail, toggleFavorite, toggleLike } from '@/api/post'
import { useUserStore } from '@/stores/user'
import { avatarColor } from '@/utils/avatar'
import { timeAgo, ttlLabel } from '@/utils/timeAgo'
import CommentList from '@/components/CommentList.vue'
import { emotionTags } from '@/stores/dict'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const post = ref(null)
const loading = ref(true)
const destroyed = ref(false)
const loadFailed = ref(false)
const acting = ref(false)

const emotionLabel = () => emotionTags.find((t) => t.value === post.value?.emotionTag && t.value !== 'none')?.label || ''

async function load() {
  loading.value = true
  loadFailed.value = false
  destroyed.value = false
  try {
    post.value = await getPostDetail(route.params.id)
  } catch (e) {
    // 20002(已销毁)/10004(不存在)等由 request 层 toast;此处按失败态处理并区分销毁
    destroyed.value = /已销毁/.test(e?.message || '')
    loadFailed.value = !destroyed.value
  } finally {
    loading.value = false
  }
}

async function toggle(action) {
  if (!userStore.isLoggedIn) { router.push({ path: '/login', query: { redirect: route.fullPath } }); return }
  if (!post.value || acting.value) return
  acting.value = true
  try {
    if (action === 'like') {
      const res = await toggleLike(post.value.postId, post.value.liked)
      post.value.liked = res.liked
      post.value.likeCount = res.likeCount
    } else {
      const res = await toggleFavorite(post.value.postId, post.value.favorited)
      post.value.favorited = res.favorited
      post.value.favoriteCount = res.favoriteCount
    }
  } finally {
    acting.value = false
  }
}

onMounted(load)
```

模板结构(`v-loading="loading"` 的 `.detail-card`):

- `destroyed` → 整页展示「内容已销毁」(友好提示 + 返回首页按钮),**不展示任何内容**。
- `loadFailed` → 重试按钮。
- `post`:
  - 头部:头像(种子色)+ 昵称 + `isAuthor` 时「楼主」tag + 情绪标签 + ipRegion + 时间。
  - `post.status === 'blocked'` → 警示条「该内容因违规已被限制展示(仅自己可见)」。
  - 正文;图片九宫格(`post.images`,点击新窗口打开)。
  - 互动行:👍 `post.likeCount`(高亮 `post.liked`)、⭐ `post.favoriteCount`(高亮 `post.favorited`),按钮调 `toggle`;举报按钮 `disabled` 文案「举报(阶段五接入)」。
  - `post.destroyAt` 的 TTL 文案。
  - **AI 回复块**(`post.aiReply` 存在时):回复内容 + **必须渲染 `aiReply.aiDisclosureText`**(badge「本回复由 AI 生成」,取自 `aiDisclosureText` 字段,不为空兜底)。注释标注 FR-AI-005 法定义务。
  - `<CommentList :post-id="post.postId" />`。

- [ ] **Step 2: 构建(与 Task 7 共同验证)**

Run: `cd frontend && npm run build`
Expected: 成功(Task 7 完成前此步暂缓,见下)。

- [ ] **Step 3: 提交(与 Task 7 合并提交,因详情页依赖 CommentList)**

```bash
git add frontend/src/views/post/PostDetail.vue frontend/src/components/CommentList.vue
git commit -m "feat: 帖子详情页 + 评论组件(阶段三任务 2/5)"
```

---

### Task 7: 评论组件 CommentList

**Files:**
- Create: `frontend/src/components/CommentList.vue`

**Interfaces:**
- Consumes: `getComments(postId, params)`、`createComment(postId, data)`(api/post.js)、`avatarColor/timeAgo`(Task 2)、`useUserStore`。
- Produces: 组件 props `{ postId }`,供 Task 6 使用。

- [ ] **Step 1: 实现**

`<script setup>`:

```js
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { createComment, getComments } from '@/api/post'
import { useUserStore } from '@/stores/user'
import { avatarColor } from '@/utils/avatar'
import { timeAgo } from '@/utils/timeAgo'

const props = defineProps({ postId: { type: [Number, String], required: true } })
const router = useRouter()
const userStore = useUserStore()

const comments = ref([])
const loading = ref(true)
const loadFailed = ref(false)
const inputText = ref('')
const replyTo = ref(null) // { commentId, displayName }
const sending = ref(false)
const expanded = ref({}) // commentId -> 是否已展开全部回复

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    const res = await getComments(props.postId)
    comments.value = res.list || []
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function expandReplies(parent) {
  if (expanded.value[parent.commentId]) return
  const res = await getComments(props.postId, { parentId: parent.commentId })
  const fresh = [...(res.list || [])]
  parent.replies = fresh
  expanded.value[parent.commentId] = true
}

function startReply(c) {
  if (!userStore.isLoggedIn) { router.push({ path: '/login', query: { redirect: routeFull() } }); return }
  replyTo.value = { commentId: c.commentId, displayName: c.displayName }
  inputText.value = `回复 @${c.displayName}：`
}

function routeFull() { return window.location.pathname + window.location.search }

async function send() {
  if (!userStore.isLoggedIn) { router.push({ path: '/login' }); return }
  const text = inputText.value.trim()
  if (!text) return
  const target = replyTo.value
  sending.value = true
  try {
    const res = await createComment(props.postId, { content: text, parentId: target?.commentId ?? null })
    if (res.status === 'pending') {
      ElMessage.info('评论正在审核,通过后展示')
    } else if (target) {
      if (!expanded.value[target.commentId]) await expandReplies(comments.value.find((c) => c.commentId === target.commentId))
      else {
        const parent = comments.value.find((c) => c.commentId === target.commentId)
        parent.replies = [...(parent.replies || []), { commentId: res.commentId, displayName: res.displayName, avatarSeed: '', content: text, likeCount: 0, createdAt: res.createdAt, replies: [], isAuthor: false }]
      }
    } else {
      comments.value = [...comments.value, { commentId: res.commentId, displayName: res.displayName, avatarSeed: '', content: text, isAuthor: false, likeCount: 0, createdAt: res.createdAt, replies: [], status: res.status }]
    }
    replyTo.value = null
    inputText.value = ''
  } finally {
    sending.value = false
  }
}

onMounted(load)
```

模板:

- 标题「评论 (N)」;`loading`/`loadFailed` 重试。
- 每条父评论:头像(种子色)+ 昵称 + `isAuthor` → 「楼主」tag + `status==='pending'` → 「审核中」tag + 时间 + 正文 + 「回复」按钮。
- 其下 `replies`(每条二级回复同样渲染,「回复 @xxx」前缀已含在 content 里或按 `replyToName`);若后端返回的 replies 少于 3 条且未展开且 `(parent.replies?.length || 0) > 0` → 展示「展开更多」(调 `expandReplies`)。
- 底部输入区:登录时 `el-input`(placeholder:回复对象时「回复 @昵称…」,否则「说点什么…」,1-1000 字 maxlength)+ 「发布评论」按钮;未登录显示「登录后参与评论」链接。

- [ ] **Step 2: 与 Task 6 一起构建验证**

Run: `cd frontend && npm run build`
Expected: 成功。

- [ ] **Step 3: 提交(Task 6 的合并提交)**

见 Task 6 Step 3。

---

### Task 8: 我的内容三页 + 路由 + Profile 跳转

**Files:**
- Create: `frontend/src/views/user/MyPosts.vue`、`frontend/src/views/user/MyComments.vue`、`frontend/src/views/user/MyFavorites.vue`
- Modify: `frontend/src/router/index.js`(三个路由)、`frontend/src/views/user/Profile.vue`(计数卡跳转)

**Interfaces:**
- Consumes: `getMyPosts(params)` / `getComments`(我的评论用 `getMyComments`?注意:3.1.7 无独立包装 → **本任务为 `api/user.js` 补 `getMyComments(params)` / `getMyFavorites(params)` 包装,测试先行**,见 Step 1)、`useCursorList`、`isPostGone`、`PostCard`、`EmptyState`。
- Produces: 三个页面。

- [ ] **Step 1: 补 api 包装(测试先行)**

`frontend/src/api/user.test.js` 增加:

```js
  it('getMyComments 走 GET /user/comments 参数进 params', async () => {
    await getMyComments({ cursor: 1, size: 10 })
    expect(request.get).toHaveBeenCalledWith('/user/comments', { params: { cursor: 1, size: 10 } })
  })

  it('getMyFavorites 走 GET /user/favorites', async () => {
    await getMyFavorites({ cursor: 1 })
    expect(request.get).toHaveBeenCalledWith('/user/favorites', { params: { cursor: 1 } })
  })
```

Run → FAIL → 在 `api/user.js` 增加:

```js
export function getMyComments(params) {
  return request.get('/user/comments', { params })
}

export function getMyFavorites(params) {
  return request.get('/user/favorites', { params })
}
```

Run → PASS。

- [ ] **Step 2: 实现三个页面**

`MyPosts.vue`(核心逻辑;模板:状态筛选 tab + PostCard 列表 + 哨兵上滑 + EmptyState):

```js
import { ref } from 'vue'
import { getMyPosts } from '@/api/user'
import { useCursorList } from '@/composables/useCursorList'
import PostCard from '@/components/PostCard.vue'
import EmptyState from '@/components/EmptyState.vue'

const status = ref('') // ''=全部
const STATUS_TABS = [
  { value: '', label: '全部' },
  { value: 'published', label: '已发布' },
  { value: 'pending', label: '审核中' },
  { value: 'blocked', label: '已屏蔽' },
]

const feed = useCursorList(({ cursor, size }) => getMyPosts({ status: status.value || undefined, cursor, size }), { size: 10 })

async function switchStatus(v) {
  status.value = v
  await feed.reset()
}
// onMounted feed.reset() + IntersectionObserver 哨兵(同 Home 模式)
```

blocked 帖子卡片上方渲染说明条「该内容因违规已被限制展示(仅自己可见)」。

`MyComments.vue`(核心逻辑):

```js
import { getMyComments } from '@/api/user'
import { useCursorList } from '@/composables/useCursorList'
import { isPostGone } from '@/utils/postStatus'
import { timeAgo } from '@/utils/timeAgo'
import EmptyState from '@/components/EmptyState.vue'

const feed = useCursorList(({ cursor, size }) => getMyComments({ cursor, size }), { size: 10 })
// 每条:内容 + displayName + 时间 + post.contentSnippet 摘要
// isPostGone(post.status) → 整条置灰、class "gone"、不可点击跳转;否则 router-link 到 /posts/{postId}
```

`MyFavorites.vue`:

```js
import { getMyFavorites } from '@/api/user'
import { useCursorList } from '@/composables/useCursorList'
import PostCard from '@/components/PostCard.vue'
import EmptyState from '@/components/EmptyState.vue'

const feed = useCursorList(({ cursor, size }) => getMyFavorites({ cursor, size }), { size: 10 })
// 复用 PostCard(3.1.8 设计:字段与 3.4.4 一致,favorited 恒 true)
```

路由(`router/index.js` UserLayout children 内加):

```js
{ path: 'my-posts', name: 'MyPosts', component: () => import('@/views/user/MyPosts.vue'), meta: { title: '我的树洞', requiresAuth: true } },
{ path: 'my-comments', name: 'MyComments', component: () => import('@/views/user/MyComments.vue'), meta: { title: '我的评论', requiresAuth: true } },
{ path: 'my-favorites', name: 'MyFavorites', component: () => import('@/views/user/MyFavorites.vue'), meta: { title: '我的收藏', requiresAuth: true } },
```

`Profile.vue` 计数卡接通跳转:三个 `.count-card` 改为 `<router-link :to="'/my-posts'|'/my-comments'|'/my-favorites'" class="count-card">`(阶段二预留的跳转点)。

- [ ] **Step 3: 测试 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿。

- [ ] **Step 4: 提交**

```bash
git add frontend/src/views/user/ frontend/src/api/user.js frontend/src/api/user.test.js frontend/src/router/index.js
git commit -m "feat: 我的内容三页 + 路由 + 计数卡跳转(阶段三任务 8)"
```

---

### Task 9: 验证 + 真实联调尝试 + 文档

**Files:**
- Modify: `frontend/docs/前端修改记录.md`(追加记录 6)
- Create: `frontend/docs/2026-11-08-阶段三联调验证记录.md`

- [ ] **Step 1: 全量测试与构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿。构建产物检查:`grep -r "mock" frontend/dist/assets/*.js | head` —— **默认构建不得含 mock 标识**(Review Focus 6)。

- [ ] **Step 2: mock 模式 dev server 冒烟**

```bash
cd frontend && npm run dev  # 后台
curl -s http://127.0.0.1:5173/ | head   # dev server 正常
```

通过 vite 代理调 mock(接口即前端 mock adapter):`curl -s "http://127.0.0.1:5173/api/v1/posts?school=演示大学"` → 断言 `code=0` 且 `list` 非空;`curl -s "http://127.0.0.1:5173/api/v1/posts/201"` → 断言含 `aiReply.aiDisclosureText`。

- [ ] **Step 3: 真实后端联调尝试(库已连接)**

```bash
cd backend && mvn spring-boot:run  # 后台
until curl -s http://127.0.0.1:8080/api/v1/health | grep -q code; do sleep 2; done
```

若启动成功:经 vite 代理跑 D18/D23 冒烟(注册临时账号 → `GET /posts?school=…` → 发帖 → 详情 → 评论 → 点赞 → 我的三页);**若失败**,记录失败原因(mock 模式结果仍作为走查证据,真实联调标记待环境)。
⚠️ 若后端启动过程中出现**代码报错**(而非环境缺库类错误),**不修后端**,只记录并报告牢大。

- [ ] **Step 4: 文档**

`前端修改记录.md` 追加记录 6:阶段三前端全部任务 + mock 数据层(axios adapter、`VITE_USE_MOCK` 开关、dev 默认开启)+ like/favorite `{cancel}` 契约修正 + 新增 `api/user.js` 的 `getMyComments/getMyFavorites` 包装;同步状态「待同步」。
`2026-11-08-阶段三联调验证记录.md`:Step 2/3 实际输出逐项记录。

- [ ] **Step 5: 提交**

```bash
git add frontend/docs/
git commit -m "docs: 阶段三验证记录 + 前端修改记录"
```

---

### Task 10: 推送

- [ ] **Step 1: 推送**

```bash
git push origin frontend
```

若被拒(远程有新提交):`git pull --rebase origin frontend` 后重推。

---

## 自检记录

- **Spec 覆盖**:spec §2 任务表 → Task 1-10 一一对应;§3.1 契约修正 → Task 1/8;§3.2 mock → Task 1/9;§3.3 游客学校 → Task 2/4;§3.4 分页复用 → Task 2;§3.5 测试口径 → 各任务测试;§4 验收 → Task 9;§5 边界(不做编辑/删除/AiReplyBubble 独立组件)→ 各任务无越界。✓
- **占位符扫描**:无 TBD;所有步骤含完整代码或明确指令。✓
- **类型一致性**:Task 1 Produces(`toggleLike(postId, cancel)`、`paginateByIdDesc`、`mockAdapter`)与 Task 4/6/9 Consumes 核对一致;Task 2 Produces 与 Task 3/4/5/6/7/8 Consumes 一致(`avatarColor/ttlLabel/timeAgo/TTL_OPTIONS/useCursorList`);Task 7 的 `CommentList` 由 Task 6 消费,合并提交已注明。✓
- **Review Focus 落位**:①→Task 2 `guestSchool.test.js` + Task 4 `ensureSchool`;②→Task 2 `ttlOptions.test.js` + Task 5 确认弹窗;③→Task 6 AI 块 + Task 9 冒烟断言;④→Task 2 `useCursorList.test.js` 竞态用例;⑤→Task 2 `postStatus.test.js` + Task 8 置灰;⑥→Task 1 接线条件 + Task 9 构建产物检查;⑦→Task 1 `post.test.js`。✓
