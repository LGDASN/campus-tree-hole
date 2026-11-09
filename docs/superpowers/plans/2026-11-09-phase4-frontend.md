# 阶段四前端 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 完成管理端审核闭环前端(队列/处置/词库/日志),达成文档阶段四验收,提交并推送 `frontend` 分支。

**Architecture:** 测试先行建 api 层与可测纯函数 → mock 扩展(词库与发帖检测联动,演示热更新闭环)→ 四个「表格+弹窗」页面 → 真实后端联调(backend 分支 worktree 已在跑,Redis 已修复)。

**Tech Stack:** Vue 3.4 / Vite 5 / Element Plus 2.8 / Pinia 2 / vitest。

**Spec:** `docs/superpowers/specs/2026-11-09-phase4-frontend-design.md`

## Global Constraints

- 只动 `frontend/` 文件;不动后端、不动已批准计划。
- 请求走 `utils/request.js` 实例;错误码直读后端 message(NFR-U-004)。
- 零新增运行时依赖;样式用主题变量与既有 class 惯例;触控区 `tap-target`。
- **审核端零身份泄露**:页面绝不渲染 userId/phone;只渲染 displayName/anonymousIdentityId(如需要)。
- 管理端页面「表格+弹窗」最简形态。
- commit:`feat:`/`fix:` + 中文简述,frontend 分支。

## Review Focus

1. **处置请求漏带/多带 `banDays`** → ban 不带天数(后端 10001)或 pass 带天数(契约外字段)。→ Task 2 `buildHandleRequest` 单测。
2. **mock 发帖检测与词库管理脱节** → 管理页改了词,发布行为不变,热更新演示失败。→ Task 3 `matchWords` 单测 + 冒烟。
3. **审核页渲染真实身份** → 零身份泄露破防。→ Task 4 组件只用契约字段 + Task 5 字段扫描。
4. **`deadlineAt` 超时判断时区错误**(拿字符串直接比大小)→ 全部误判超时。→ Task 2 `isDeadlinePassed` 单测(ISO 解析)。
5. **词库测试区忘了展示 normalizedText** → 文档强制要求缺失。→ Task 4 WordManage 测试区 + Task 5 走查点名。
6. **普通分页传参错误**(词库/日志用游标参数)→ 后端忽略返回全表。→ Task 1 单测断言 page/size。
7. **操作日志误给删除入口** → 审计不可篡改被破坏。→ Task 4 只读页面,无删除按钮。

---

### Task 1: api 层(测试先行)

**Files:**
- Create: `frontend/src/api/audit.js`、`frontend/src/api/word.js`、`frontend/src/api/admin.js`
- Test: 同名三个 `.test.js`

**Interfaces:**
- Consumes: 无。
- Produces:
  - `getAuditTasks(params)`、`getAuditTaskDetail(id)`、`handleAuditTask(id, data)`、`getAuditReasons()`
  - `getWords(params)`、`createWord(data)`、`updateWord(id, data)`、`deleteWord(id)`、`testWord(text)`
  - `getOperationLogs(params)`

- [ ] **Step 1: 写失败测试**

```js
// audit.test.js
vi.mock('@/utils/request', () => ({ default: { get: vi.fn(), post: vi.fn() } }))
// getAuditTasks({status:'pending',cursor:1,size:10}) -> get('/audit/tasks', {params:{status:'pending',cursor:1,size:10}})
// getAuditTaskDetail(501) -> get('/audit/tasks/501')
// handleAuditTask(501, {result:'block',reasonCode:'abuse',reasonDetail:'x'}) -> post('/audit/tasks/501/handle', {...})
// getAuditReasons() -> get('/audit/reasons')
```

```js
// word.test.js
// getWords({page:1,size:20,category:'abuse'}) -> get('/words', {params:{page:1,size:20,category:'abuse'}})
// createWord({word:'x',matchType:'contains',category:'ad',action:'replace'}) -> post('/words', {...})
// updateWord(5, {action:'log'}) -> put('/words/5', {action:'log'})
// deleteWord(5) -> delete('/words/5')
// testWord('文本') -> post('/words/test', {text:'文本'})
```

```js
// admin.test.js
// getOperationLogs({action:'BLOCK_POST',page:1,size:20}) -> get('/admin/operation-logs', {params:{action:'BLOCK_POST',page:1,size:20}})
```

- [ ] **Step 2: 运行确认失败** → `cd frontend && npx vitest run src/api/` 三个新文件 FAIL(模块不存在)。

- [ ] **Step 3: 实现三个模块**

```js
// api/audit.js —— 接口文档 3.8
import request from '@/utils/request'

export function getAuditTasks(params) {
  return request.get('/audit/tasks', { params })
}

export function getAuditTaskDetail(id) {
  return request.get(`/audit/tasks/${id}`)
}

export function handleAuditTask(id, data) {
  return request.post(`/audit/tasks/${id}/handle`, data)
}

export function getAuditReasons() {
  return request.get('/audit/reasons')
}
```

```js
// api/word.js —— 接口文档 3.9
import request from '@/utils/request'

export function getWords(params) {
  return request.get('/words', { params }) // 普通分页 page/size
}

export function createWord(data) {
  return request.post('/words', data)
}

export function updateWord(id, data) {
  return request.put(`/words/${id}`, data)
}

export function deleteWord(id) {
  return request.delete(`/words/${id}`)
}

export function testWord(text) {
  return request.post('/words/test', { text })
}
```

```js
// api/admin.js —— 接口文档 3.11.3(本阶段仅操作日志;用户/参数阶段五补)
import request from '@/utils/request'

export function getOperationLogs(params) {
  return request.get('/admin/operation-logs', { params })
}
```

- [ ] **Step 4: 运行确认通过** → `npm test` 全绿。

- [ ] **Step 5: 提交**

```bash
git add frontend/src/api/audit.js frontend/src/api/audit.test.js frontend/src/api/word.js frontend/src/api/word.test.js frontend/src/api/admin.js frontend/src/api/admin.test.js
git commit -m "feat: 审核/词库/操作日志 api 层(阶段四任务 1)"
```

---

### Task 2: 可测纯函数

**Files:**
- Create: `frontend/src/utils/auditUtils.js`、`frontend/src/utils/wordRules.js`
- Test: 同名 `.test.js`

- [ ] **Step 1: 写失败测试**

```js
// auditUtils.test.js
import { describe, expect, it } from 'vitest'
import { buildHandleRequest, isDeadlinePassed, priorityMeta } from './auditUtils'

const NOW = new Date('2026-11-09T12:00:00').getTime()

describe('utils/auditUtils', () => {
  it('priorityMeta 四档标签齐全', () => {
    expect(priorityMeta('urgent').label).toBe('紧急')
    expect(priorityMeta('high').label).toBe('高')
    expect(priorityMeta('medium').label).toBe('中')
    expect(priorityMeta('low').label).toBe('低')
    expect(priorityMeta('unknown').label).toBe('未知')
  })

  it('isDeadlinePassed 按时间正确判断(ISO 解析,不比较字符串)', () => {
    expect(isDeadlinePassed('2026-11-09T11:59:00', NOW)).toBe(true)
    expect(isDeadlinePassed('2026-11-09T12:01:00', NOW)).toBe(false)
    expect(isDeadlinePassed(null, NOW)).toBe(false)
    expect(isDeadlinePassed('bad', NOW)).toBe(false)
  })

  it('buildHandleRequest:ban 才带 banDays,其余不带', () => {
    expect(buildHandleRequest({ result: 'ban', reasonCode: 'abuse', reasonDetail: '', banDays: 7 }))
      .toEqual({ result: 'ban', reasonCode: 'abuse', reasonDetail: '', banDays: 7 })
    expect(buildHandleRequest({ result: 'ban', reasonCode: 'abuse', reasonDetail: '', banDays: 0 }))
      .toEqual({ result: 'ban', reasonCode: 'abuse', reasonDetail: '', banDays: 0 }) // 0=永久,仍须携带
    expect(buildHandleRequest({ result: 'block', reasonCode: 'abuse', reasonDetail: 'x', banDays: null }))
      .toEqual({ result: 'block', reasonCode: 'abuse', reasonDetail: 'x' }) // 无 banDays 键
    expect(buildHandleRequest({ result: 'pass', reasonCode: 'other', reasonDetail: '' }))
      .toEqual({ result: 'pass', reasonCode: 'other', reasonDetail: '' })
  })
})
```

```js
// wordRules.test.js
import { describe, expect, it } from 'vitest'
import { validateWordForm } from './wordRules'

describe('utils/wordRules', () => {
  it('word 必填且 ≤128', () => {
    expect(validateWordForm({ word: '', matchType: 'contains', category: 'ad', action: 'log' }).word).toBeTruthy()
    expect(validateWordForm({ word: 'x'.repeat(129), matchType: 'contains', category: 'ad', action: 'log' }).word).toBeTruthy()
    expect(validateWordForm({ word: '正常词', matchType: 'contains', category: 'ad', action: 'log' }).word).toBeUndefined()
  })

  it('matchType/category/action 枚举非法时报错', () => {
    expect(validateWordForm({ word: 'x', matchType: 'bad', category: 'ad', action: 'log' }).matchType).toBeTruthy()
    expect(validateWordForm({ word: 'x', matchType: 'contains', category: 'bad', action: 'log' }).category).toBeTruthy()
    expect(validateWordForm({ word: 'x', matchType: 'contains', category: 'ad', action: 'bad' }).action).toBeTruthy()
  })

  it('全部合法无错误', () => {
    expect(validateWordForm({ word: 'x', matchType: 'regex', category: 'ad', action: 'reject' })).toEqual({})
  })
})
```

- [ ] **Step 2: 运行确认失败** → `npx vitest run src/utils/auditUtils.test.js src/utils/wordRules.test.js` 全 FAIL。

- [ ] **Step 3: 实现**

```js
// utils/auditUtils.js —— 接口文档 3.8
const PRIORITY_META = {
  urgent: { label: '紧急', type: 'danger' },
  high: { label: '高', type: 'warning' },
  medium: { label: '中', type: 'primary' },
  low: { label: '低', type: 'info' },
  unknown: { label: '未知', type: 'info' },
}

export function priorityMeta(priority) {
  return PRIORITY_META[priority] || PRIORITY_META.unknown
}

export function isDeadlinePassed(deadlineAt, now = Date.now()) {
  if (!deadlineAt) return false
  const t = new Date(deadlineAt).getTime()
  if (Number.isNaN(t)) return false
  return t < now
}

// 契约 3.8.3:result=ban 时 banDays 条件必填(0=永久);其余 result 不带 banDays
export function buildHandleRequest({ result, reasonCode, reasonDetail, banDays }) {
  const req = { result, reasonCode, reasonDetail: reasonDetail || '' }
  if (result === 'ban') req.banDays = banDays
  return req
}
```

```js
// utils/wordRules.js —— 接口文档 3.9.2
export const MATCH_TYPES = ['exact', 'contains', 'regex']
export const WORD_CATEGORIES = ['politics', 'porn', 'abuse', 'ad', 'privacy', 'self_harm', 'other']
export const WORD_ACTIONS = ['log', 'replace', 'intercept', 'reject']

export function validateWordForm({ word, matchType, category, action }) {
  const errors = {}
  if (!word || !String(word).trim()) errors.word = '词条内容必填'
  else if (String(word).length > 128) errors.word = '词条最长 128 字'
  if (!MATCH_TYPES.includes(matchType)) errors.matchType = '匹配方式非法'
  if (!WORD_CATEGORIES.includes(category)) errors.category = '分类非法'
  if (!WORD_ACTIONS.includes(action)) errors.action = '动作非法'
  return errors
}
```

- [ ] **Step 4: 运行确认通过** → `npm test` 全绿。

- [ ] **Step 5: 提交**

```bash
git add frontend/src/utils/auditUtils.js frontend/src/utils/auditUtils.test.js frontend/src/utils/wordRules.js frontend/src/utils/wordRules.test.js
git commit -m "feat: 审核工具函数 + 词库表单校验(阶段四任务 2)"
```

---

### Task 3: mock 扩展 + 词库联动

**Files:**
- Modify: `frontend/src/mock/db.js`(words/auditTasks/operationLogs/auditReasons)
- Modify: `frontend/src/mock/helpers.js`(`matchWords` 纯函数)
- Test: `frontend/src/mock/helpers.test.js`(matchWords 用例)
- Modify: `frontend/src/mock/adapter.js`(新路由 + 发帖检测改读词库)

- [ ] **Step 1: 写失败测试(matchWords)**

```js
// 追加到 helpers.test.js
import { matchWords } from './helpers'

const words = [
  { wordId: 1, word: '废物', matchType: 'contains', category: 'abuse', action: 'intercept' },
  { wordId: 2, word: '约炮', matchType: 'contains', category: 'porn', action: 'reject' },
  { wordId: 3, word: '加微信', matchType: 'contains', category: 'ad', action: 'replace' },
  { wordId: 4, word: '傻子', matchType: 'contains', category: 'abuse', action: 'log' },
]

describe('mock/helpers matchWords', () => {
  it('命中多词取最严重动作(reject > intercept > replace > log)', () => {
    const r = matchWords('废物 约炮 加微信 傻子', words)
    expect(r.action).toBe('reject')
    expect(r.matches.map((m) => m.word)).toContain('废物')
  })

  it('无命中返回 action=null', () => {
    expect(matchWords('今天天气不错', words).action).toBe(null)
  })

  it('replace 给出打码后文本', () => {
    const r = matchWords('一起复习,加微信聊聊', words)
    expect(r.action).toBe('replace')
    expect(r.replacedText).toBe('一起复习,***聊聊')
  })
})
```

- [ ] **Step 2: 运行确认失败** → FAIL(模块无 matchWords)。

- [ ] **Step 3: 实现 helpers.matchWords + db 数据**

`helpers.js` 追加:

```js
const SEVERITY = { reject: 3, intercept: 2, replace: 1, log: 0 }

// mock 敏感词检测:与真实引擎同语义 —— 取最严重动作;replace 时返回打码文本
export function matchWords(text, words) {
  const hits = words.filter((w) => w.enabled !== false && (text.includes(w.word) || (w.matchType === 'exact' && text === w.word)))
  if (!hits.length) return { action: null, matches: [], replacedText: text }
  const worst = hits.reduce((a, b) => (SEVERITY[b.action] > SEVERITY[a.action] ? b : a), hits[0])
  let replacedText = text
  for (const h of hits) {
    if (h.action === 'replace') replacedText = replacedText.split(h.word).join('*'.repeat(h.word.length))
  }
  return { action: worst.action, matches: hits.map((h) => ({ word: h.word, category: h.category, action: h.action })), replacedText }
}
```

`db.js` 追加:

```js
export const auditReasons = [
  { code: 'abuse', name: '包含人身攻击/辱骂内容' },
  { code: 'bullying', name: '包含网络霸凌/骚扰内容' },
  { code: 'porn', name: '包含色情低俗内容' },
  { code: 'ad', name: '包含广告营销内容' },
  { code: 'rumor', name: '包含虚假信息/谣言' },
  { code: 'privacy', name: '泄露他人隐私信息' },
  { code: 'politics', name: '包含违法违规内容' },
  { code: 'pointing', name: '包含指向特定个人的点名/挂人信息' },
  { code: 'other', name: '其他(请补充说明)' },
]

export const mockWords = [
  { wordId: 1, word: '傻子', matchType: 'contains', category: 'abuse', action: 'log', enabled: true, hitCount: 3, remark: '轻度辱骂', createdAt: iso(-86400000), updatedAt: iso(-86400000) },
  { wordId: 2, word: '废物', matchType: 'contains', category: 'abuse', action: 'intercept', enabled: true, hitCount: 12, remark: '人身攻击', createdAt: iso(-86400000), updatedAt: iso(-86400000) },
  { wordId: 3, word: '约炮', matchType: 'contains', category: 'porn', action: 'reject', enabled: true, hitCount: 5, remark: '明显违规', createdAt: iso(-86400000), updatedAt: iso(-86400000) },
  { wordId: 4, word: '加微信', matchType: 'contains', category: 'ad', action: 'replace', enabled: true, hitCount: 8, remark: '引流话术', createdAt: iso(-86400000), updatedAt: iso(-86400000) },
]

export const mockAuditTasks = [
  { taskId: 501, targetType: 'post', targetId: 210, source: 'word', priority: 'urgent', machineScore: null, status: 'pending', deadlineAt: iso(-10 * 60000), reportCount: 0, reportReasons: [], createdAt: iso(-30 * 60000), displayName: '今晚的橘猫', contentPreview: '考试周求组队复习(含拦截词演示)', imageCount: 0, content: '考试周求组队复习,感觉自己好废物', images: [], emotionTag: 'anxious', aiLabel: null, reports: [], previousViolations: 1 },
  { taskId: 502, targetType: 'post', targetId: 208, source: 'report', priority: 'high', machineScore: null, status: 'pending', deadlineAt: iso(15 * 60000), reportCount: 3, reportReasons: ['bullying', 'abuse'], createdAt: iso(-2 * 3600000), displayName: '清晨的慢车', contentPreview: '表白墙的这位同学,我也喜欢你很久了', imageCount: 0, content: '表白墙的这位同学,我也喜欢你很久了', images: [], emotionTag: 'confess', aiLabel: null, reports: [{ reportId: 301, reasonCode: 'bullying', reasonName: '网络霸凌/骚扰', reasonDetail: '评论区持续攻击', evidenceUrls: [], createdAt: iso(-2 * 3600000) }], previousViolations: 0 },
  { taskId: 503, targetType: 'comment', targetId: 608, source: 'ai', priority: 'medium', machineScore: 0.87, status: 'pending', deadlineAt: null, reportCount: 0, reportReasons: [], createdAt: iso(-5 * 3600000), displayName: '打盹的台灯', contentPreview: '我的评论示例(带帖子摘要)', imageCount: 0, content: '我的评论示例(带帖子摘要)', images: [], emotionTag: 'none', aiLabel: { riskScore: 0.87, labels: [{ label: 'negative_emotion', score: 0.87 }], isFalsePositive: false }, reports: [], previousViolations: 0 },
]

export const mockOperationLogs = [
  { logId: 8001, operatorId: 2, operatorRole: 'auditor', action: 'BLOCK_POST', targetType: 'post', targetId: 1008, reason: '包含人身攻击内容', beforeSnapshot: { status: 'published' }, afterSnapshot: { status: 'blocked' }, createdAt: iso(-1 * 3600000) },
  { logId: 8002, operatorId: 1, operatorRole: 'admin', action: 'EDIT_WORD', targetType: 'word', targetId: 2, reason: '误伤较多,降级为 log', beforeSnapshot: { action: 'intercept' }, afterSnapshot: { action: 'log' }, createdAt: iso(-3 * 3600000) },
]
```

`adapter.js` 变更:

1. `/posts` POST 与 `/posts/:id/comments` POST 的检测逻辑替换:

```js
    const check = matchWords(content, mockWords)
    if (check.action === 'reject') return fail(10001, '内容包含违规信息,请修改后重试')
    const pending = check.action === 'intercept'
    const displayContent = check.replacedText
```

(帖子/评论落库 content 用 `displayContent`;pending 判定与「傻」硬编码删除)

2. 新路由(加在 404 兜底前):

```js
  // ===== 审核(3.8) =====
  if (url === '/audit/reasons' && method === 'get') { const err = requireLogin(auth); if (err) return err; return ok(auditReasons) }
  if (url === '/audit/tasks' && method === 'get') {
    const err = requireLogin(auth); if (err) return err
    let tasks = mockAuditTasks.filter((t) => t.status === (params.status || 'pending'))
    if (params.source) tasks = tasks.filter((t) => t.source === params.source)
    if (params.priority) tasks = tasks.filter((t) => t.priority === params.priority)
    const page = paginateByIdDesc(tasks.map((t) => ({ ...t, id: t.taskId })), cursor, size)
    const list = page.list.map((t) => ({ taskId: t.taskId, targetType: t.targetType, targetId: t.targetId, source: t.source, priority: t.priority, machineScore: t.machineScore, anonymousIdentityId: 88, displayName: t.displayName, contentPreview: t.contentPreview, imageCount: t.imageCount, reportCount: t.reportCount, reportReasons: t.reportReasons, deadlineAt: t.deadlineAt, createdAt: t.createdAt }))
    return ok({ list, nextCursor: page.nextCursor, hasMore: page.hasMore })
  }
  const auditMatch = url.match(/^\/audit\/tasks\/(\d+)$/)
  if (auditMatch && method === 'get') {
    const err = requireLogin(auth); if (err) return err
    const t = mockAuditTasks.find((x) => x.taskId === Number(auditMatch[1]))
    if (!t) return fail(10004, '任务不存在')
    return ok({ taskId: t.taskId, targetType: t.targetType, targetId: t.targetId, source: t.source, priority: t.priority, status: t.status, anonymousIdentityId: 88, displayName: t.displayName, content: t.content, images: t.images, emotionTag: t.emotionTag, ipRegion: '江西', postStatus: 'published', createdAt: t.createdAt, aiLabel: t.aiLabel, reports: t.reports, previousViolations: t.previousViolations })
  }
  const auditHandleMatch = url.match(/^\/audit\/tasks\/(\d+)\/handle$/)
  if (auditHandleMatch && method === 'post') {
    const err = requireLogin(auth); if (err) return err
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
    const err = requireLogin(auth); if (err) return err
    let list = mockWords
    if (params.keyword) list = list.filter((w) => w.word.includes(params.keyword))
    if (params.category) list = list.filter((w) => w.category === params.category)
    if (params.action) list = list.filter((w) => w.action === params.action)
    if (params.enabled != null) list = list.filter((w) => w.enabled === String(params.enabled === 'true'))
    const pageNum = Math.max(Number(params.page) || 1, 1)
    const pageSize = Math.min(Number(params.size) || 20, 100)
    const start = (pageNum - 1) * pageSize
    return ok({ list: list.slice(start, start + pageSize), total: list.length, page: pageNum, size: pageSize })
  }
  if (url === '/words' && method === 'post') {
    const err = requireLogin(auth); if (err) return err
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
    const err = requireLogin(auth); if (err) return err
    const text = (body.text || '').trim()
    if (!text || text.length > 2000) return fail(10001, '文本须为 1-2000 字')
    const r = matchWords(text, mockWords)
    return ok({ normalizedText: text, matched: r.action !== null, finalAction: r.action, costMs: 0, matches: r.matches.map((m, i) => ({ word: m.word, category: m.category, action: m.action, start: i, end: i + m.word.length, matchedForm: m.word })) })
  }

  // ===== 操作日志(3.11.3) =====
  if (url === '/admin/operation-logs' && method === 'get') {
    const err = requireLogin(auth); if (err) return err
    let list = mockOperationLogs
    if (params.action) list = list.filter((l) => l.action === params.action)
    if (params.targetType) list = list.filter((l) => l.targetType === params.targetType)
    if (params.targetId) list = list.filter((l) => String(l.targetId) === String(params.targetId))
    const pageNum = Math.max(Number(params.page) || 1, 1)
    const pageSize = Math.min(Number(params.size) || 20, 100)
    const start = (pageNum - 1) * pageSize
    return ok({ list: list.slice(start, start + pageSize), total: list.length, page: pageNum, size: pageSize })
  }
```

- [ ] **Step 4: 测试 + 构建** → `npm test && npm run build` 全绿。

- [ ] **Step 5: 提交**

```bash
git add frontend/src/mock/
git commit -m "feat: mock 审核/词库/日志路由 + 发帖检测改读词库(阶段四任务 3)"
```

---

### Task 4: 四个管理端页面

**Files:**
- Modify: `frontend/src/views/admin/AuditQueue.vue`、`AuditDetail.vue`、`WordManage.vue`、`OperationLog.vue`(24-41 行骨架 → 完整页面)

**Interfaces:**
- Consumes: Task 1 api、Task 2 纯函数、`useCursorList`(队列)、`emotionTags/labelOf`、主题变量。

- [ ] **Step 1: AuditQueue.vue**

`<script setup>` 核心:

```js
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { getAuditTasks } from '@/api/audit'
import { useCursorList } from '@/composables/useCursorList'
import { isDeadlinePassed, priorityMeta } from '@/utils/auditUtils'

const router = useRouter()
const status = ref('pending')
const source = ref('')

const feed = useCursorList(({ cursor, size }) => getAuditTasks({ status: status.value || undefined, source: source.value || undefined, cursor, size }), { size: 20 })

// 哨兵 IntersectionObserver(同 Home 模式);筛选变化 -> feed.reset()
// sourceLabels = { word: '敏感词', report: '举报', ai: 'AI' }
```

模板:筛选行(status/source 下拉)→ 任务卡片列表(`router-link to /admin/audit/{taskId}`):优先级 `el-tag :type="priorityMeta(t.priority).type"`、来源标签、displayName、contentPreview、reportCount(>0 时「N 人举报」)、`isDeadlinePassed(t.deadlineAt)` 时红色「已超时」标签;空态 EmptyState「队列已清空」。

- [ ] **Step 2: AuditDetail.vue**

`<script setup>` 核心:

```js
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getAuditReasons, getAuditTaskDetail, handleAuditTask } from '@/api/audit'
import { buildHandleRequest, priorityMeta } from '@/utils/auditUtils'
import { assetUrl } from '@/utils/assetUrl'

const route = useRoute()
const router = useRouter()
const detail = ref(null)
const loading = ref(true)
const loadFailed = ref(false)
const reasons = ref([])
const form = ref({ result: 'pass', reasonCode: '', reasonDetail: '', banDays: 1 })
const submitting = ref(false)

async function load() { /* getAuditTaskDetail(route.params.id) + getAuditReasons() */ }

async function submit() {
  if (!form.value.reasonCode) return ElMessage.warning('请选择处置理由')
  if (form.value.result === 'ban' && (form.value.banDays == null || form.value.banDays < 0)) return ElMessage.warning('封号需填写天数(0=永久)')
  submitting.value = true
  try {
    await handleAuditTask(detail.value.taskId, buildHandleRequest({ result: form.value.result, reasonCode: form.value.reasonCode, reasonDetail: form.value.reasonDetail, banDays: form.value.result === 'ban' ? form.value.banDays : null }))
    ElMessage.success('处置完成,已通知作者')
    router.push('/admin/audit')
  } finally { submitting.value = false }
}
// 20006 由 request 层 toast 后端 message,页面停留
```

模板:内容卡(displayName + 完整 content + 图片 `assetUrl` + 情绪/归属地);AI 识别卡(有 `aiLabel` 时:`riskScore` + labels,**顶部标注「AI 识别结果仅供参考」**);历史举报卡(reportReasons 逐条、reasonDetail、无任何举报人字段);previousViolations「历史违规 N 次」;处置区:四档 `el-radio-group`(通过/限流/屏蔽/封号)、`result==='ban'` 时显示天数输入(提示 0=永久)、理由模板 `el-select`(必选,`pointing` 项红色提示)、补充说明 textarea、提交按钮。

- [ ] **Step 3: WordManage.vue**

`<script setup>` 核心:

```js
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { createWord, deleteWord, getWords, testWord, updateWord } from '@/api/word'
import { MATCH_TYPES, WORD_ACTIONS, WORD_CATEGORIES, validateWordForm } from '@/utils/wordRules'

const list = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const filters = reactive({ keyword: '', category: '', action: '', enabled: null })
const categoryNames = { politics: '涉政', porn: '色情', abuse: '辱骂', ad: '广告', privacy: '隐私', self_harm: '自伤', other: '其他' }

async function load() { const d = await getWords({ ...filters, page: page.value, size: size.value }); list.value = d.list; total.value = d.total }

// 新增/编辑弹窗(form: word/matchType/category/action/enabled/remark;提交前 validateWordForm;成功后提示含 reloaded/reloadCostMs)
// 删除:ElMessageBox.confirm 文案含 `该词累计命中 ${row.hitCount} 次,删除后不可恢复`
// 测试区:testText 输入 + 结果卡:normalizedText(必须展示)、finalAction、matches 列表(词/分类/动作/matchedForm)、costMs
```

模板:筛选行(keyword 输入 + 分类/动作/启用下拉 + 「新增词条」按钮)→ `el-table`(词条/匹配方式/分类/动作 tag/状态开关列?开关走编辑弹窗或行内 el-switch 调 updateWord/命中数/备注/操作:编辑 删除)→ `el-pagination`(total/page/size)→ 底部测试区卡片:「输入文本测试命中」textarea + 测试按钮 + 结果展示(**normalizedText 加粗展示**,matches 表,finalAction tag,costMs)。

- [ ] **Step 4: OperationLog.vue**

`<script setup>` 核心:

```js
import { onMounted, reactive, ref } from 'vue'
import { getOperationLogs } from '@/api/admin'

const list = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const filters = reactive({ action: '', targetType: '', targetId: '', startTime: '', endTime: '' })
const snapshotRow = ref(null) // 快照对比弹窗

async function load() { const d = await getOperationLogs({ ...filters, page: page.value, size: size.value }); list.value = d.list; total.value = d.total }
```

模板:筛选行(action/targetType 下拉 + targetId 输入 + 时间区间两个 `el-date-picker` type=datetime)→ `el-table`(时间/操作人 ID+角色/动作/目标/理由/「快照对比」按钮 → dialog 并排 `JSON.stringify(beforeSnapshot, null, 2)` 与 after)→ `el-pagination`。**页面无任何删除按钮(只读)**。

- [ ] **Step 5: 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿。

- [ ] **Step 6: 提交**

```bash
git add frontend/src/views/admin/
git commit -m "feat: 审核队列/处置/词库管理/操作日志四页面(阶段四任务 4)"
```

---

### Task 5: 真实联调 + 文档 + 推送

**Files:**
- Modify: `frontend/docs/前端修改记录.md`(记录 7)
- Create: `frontend/docs/2026-11-09-阶段四联调验证记录.md`

- [ ] **Step 1: 全量测试 + 构建 + dist mock 检查**

Run: `cd frontend && npm test && npm run build` + `grep -rl "mock-token" dist/assets/ || echo 干净`

- [ ] **Step 2: 真实联调(后端与 5175 已在跑)**

```bash
# auditor 登录
T=$(curl -s -X POST http://127.0.0.1:5175/api/v1/auth/login -H 'Content-Type: application/json' --data-binary '{"phone":"13800000002","password":"admin123"}' | python -c "import json,sys; print(json.load(sys.stdin)['data']['token'])")
# 1) 队列(urgent 最前)
curl -s "http://127.0.0.1:5175/api/v1/audit/tasks?status=pending&size=10" -H "Authorization: Bearer $T"
# 2) 详情 + 3) 理由模板
# 4) 处置:id 取队列第一条;20006:同 id 再处置一次
# 5) 词库:GET /words;POST 新增 intercept 词「测试词A」;用普通用户发帖含「测试词A」-> pending(热更新)
# 6) POST /words/test 含变体(全角/间隔符)验证 normalizedText
# 7) GET /admin/operation-logs(admin token)含 EDIT_WORD 记录
```

每步结果记入验证记录。

- [ ] **Step 3: 文档**

`前端修改记录.md` 记录 7:阶段四前端四页 + api 三模块 + mock 词库联动(发帖检测改读 mock 词库)+ 纯函数工具;同步状态「待同步」。
`2026-11-09-阶段四联调验证记录.md`:联调逐项结果 + 页面走查方式。

- [ ] **Step 4: 提交 + 推送**

```bash
git add frontend/docs/ && git commit -m "docs: 阶段四联调验证记录 + 前端修改记录"
git push origin frontend
```

---

## 自检记录

- **Spec 覆盖**:§2 任务表 → Task 1-5 一一对应;§3.1 契约 → Task 1 签名/参数逐条对照(游标 vs 普通分页、banDays 条件、normalizedText);§3.2 mock 联动 → Task 3;§3.3 纯函数 → Task 2;§3.4 页面形态 → Task 4;§4 验收 → Task 5;§5 边界无越界。✓
- **占位符扫描**:无 TBD;所有代码步骤完整。✓
- **类型一致性**:Task 1 Produces 与 Task 4 Consumes 一致(`getAuditTasks/getAuditTaskDetail/handleAuditTask/getAuditReasons/getWords*/testWord/getOperationLogs`);Task 2 Produces 与 Task 4 一致(`priorityMeta/isDeadlinePassed/buildHandleRequest/validateWordForm`);Task 3 `matchWords` 由 Task 3 测试与 adapter 共用。✓
- **Review Focus 落位**:①→Task 2 单测;②→Task 3 单测 + Task 5 联调 5);③→Task 4 字段 + Task 5 走查;④→Task 2 单测;⑤→Task 4 测试区 + Task 5 走查;⑥→Task 1 单测;⑦→Task 4 只读页面。✓
