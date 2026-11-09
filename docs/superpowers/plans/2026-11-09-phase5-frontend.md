# 阶段五前端 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 完成阶段五前端(举报闭环 + 通知中心 + AI 标识/配置/识别结果 + 用户管理 + 参数配置),达成文档阶段五验收,提交并推送 `frontend` 分支。

**Architecture:** 测试先行建 api 层与纯函数 → mock 扩展 → 组件与页面(自底向上)→ 真实联调(举报/通知/管理端;AI 因 Key 不在 worktree 只验降级路径)。

**Tech Stack:** Vue 3.4 / Vite 5 / Element Plus 2.8 / Pinia 2 / vitest。

**Spec:** `docs/superpowers/specs/2026-11-09-phase5-frontend-design.md`

## Global Constraints

- 只动 `frontend/` 文件;请求走 request 实例;错误码直读后端 message(NFR-U-004);零新增运行时依赖;主题变量;`tap-target`。
- **AI 回复必须渲染 `aiDisclosureText`**(FR-AI-005 法定义务,空值兜底)。
- 管理端「表格+弹窗」最简形态;零身份泄露纪律同样适用(举报列表无 reporter、AI labels 无 userId)。
- commit:`feat:`/`fix:` + 中文简述,frontend 分支。

## Review Focus

1. **AI 回复漏渲染标识或兜底丢失** → 法定义务违规。→ Task 6 组件实现 + 走查点名。
2. **`self_harm` 举报被当成普通举报限制内容** → 危机干预失效。→ Task 4 弹窗危机提示 + Task 8 联调。
3. **参数保存提交全量覆盖** → 未改项被重置(部分更新语义破坏)。→ Task 2 `buildParamsPayload` 单测(只提交 diff)。
4. **未读角标与列表不一致** → 用户困惑。→ Task 5 store 乐观递减 + Task 8 联调核对。
5. **用户处置漏天数/理由,或误处置管理员** → 后端 10001/10003。→ Task 2 `buildUserStatusRequest` 单测 + Task 7 表单校验。
6. **证据上传超过 3 张** → 后端拒(契约 evidenceUrls ≤3)。→ Task 4 ImageUpload `max` prop。
7. **举报理由写死前端** → 后端加理由前端不显示。→ Task 4 理由来自 3.6.1 接口。

---

### Task 1: api 层(测试先行)

**Files:**
- Create: `frontend/src/api/report.js`、`frontend/src/api/notification.js`、`frontend/src/api/ai.js`
- Modify: `frontend/src/api/admin.js`(+users/status/params)、`frontend/src/api/admin.test.js`
- Test: 三个新 `.test.js`

**Interfaces(Produces):**
- `getReportReasons()`、`submitReport(data)`、`getMyReports(params)`
- `getNotifications(params)`、`getUnreadCount()`、`markNotificationRead(id)`、`markAllNotificationsRead()`
- `getAiLabels(params)`、`markAiFalsePositive(id, falsePositive)`、`getAiConfig()`、`updateAiConfig(data)`
- `getAdminUsers(params)`、`updateUserStatus(id, data)`、`getParams()`、`updateParams(data)`

- [ ] **Step 1: 写失败测试**

```js
// report.test.js
// getReportReasons() -> get('/reports/reasons')
// submitReport({targetType:'post',targetId:1,reasonCode:'bullying',reasonDetail:'x',evidenceUrls:['/uploads/a.jpg']}) -> post('/reports', 同体)
// getMyReports({cursor:1,size:10,status:'pending'}) -> get('/reports/mine', {params:{cursor:1,size:10,status:'pending'}})
```

```js
// notification.test.js
// getNotifications({cursor:1,size:10,type:'like'}) -> get('/notifications', {params:{...}})
// getUnreadCount() -> get('/notifications/unread-count')
// markNotificationRead(9) -> put('/notifications/9/read')
// markAllNotificationsRead() -> put('/notifications/read-all')
```

```js
// ai.test.js
// getAiLabels({minScore:0.5,cursor:1,size:20}) -> get('/ai/labels', {params:{minScore:0.5,cursor:1,size:20}})
// markAiFalsePositive(7, true) -> put('/ai/labels/7/false-positive', {falsePositive:true})
// getAiConfig() -> get('/ai/config')
// updateAiConfig({auditEnabled:false,auditThreshold:0.8}) -> put('/ai/config', {auditEnabled:false,auditThreshold:0.8})
```

```js
// admin.test.js 追加
// getAdminUsers({page:1,size:20,phone:'13900001111',status:'muted'}) -> get('/admin/users', {params:{page:1,size:20,phone:'13900001111',status:'muted'}})
// updateUserStatus(5, {status:'muted',banDays:7,reason:'x'}) -> put('/admin/users/5/status', {status:'muted',banDays:7,reason:'x'})
// getParams() -> get('/admin/params')
// updateParams({defaultTtl:604800}) -> put('/admin/params', {defaultTtl:604800})
```

- [ ] **Step 2: 运行确认失败** → `npx vitest run src/api/` 新文件 FAIL。

- [ ] **Step 3: 实现**(三个新模块照 Task 1 模式写全;admin.js 追加四个函数)

```js
// api/report.js
import request from '@/utils/request'
// 举报(接口文档 3.6):举报人身份绝不返回给被举报方
export function getReportReasons() { return request.get('/reports/reasons') }
export function submitReport(data) { return request.post('/reports', data) }
export function getMyReports(params) { return request.get('/reports/mine', { params }) }
```

```js
// api/notification.js
import request from '@/utils/request'
// 通知(接口文档 3.7):文案不含对方身份
export function getNotifications(params) { return request.get('/notifications', { params }) }
export function getUnreadCount() { return request.get('/notifications/unread-count') }
export function markNotificationRead(id) { return request.put(`/notifications/${id}/read`) }
export function markAllNotificationsRead() { return request.put('/notifications/read-all') }
```

```js
// api/ai.js
import request from '@/utils/request'
// AI 能力(接口文档 3.10):识别结果零 userId;配置绝不回显 apiKey
export function getAiLabels(params) { return request.get('/ai/labels', { params }) }
export function markAiFalsePositive(id, falsePositive) { return request.put(`/ai/labels/${id}/false-positive`, { falsePositive }) }
export function getAiConfig() { return request.get('/ai/config') }
export function updateAiConfig(data) { return request.put('/ai/config', data) }
```

`api/admin.js` 追加:

```js
export function getAdminUsers(params) { return request.get('/admin/users', { params }) }
export function updateUserStatus(id, data) { return request.put(`/admin/users/${id}/status`, data) }
export function getParams() { return request.get('/admin/params') }
export function updateParams(data) { return request.put('/admin/params', data) }
```

- [ ] **Step 4: 运行确认通过** → `npm test` 全绿。

- [ ] **Step 5: 提交** → `git add frontend/src/api/ && git commit -m "feat: 举报/通知/AI/管理端 api 层(阶段五任务 1)"`

---

### Task 2: 纯函数(测试先行)

**Files:** `frontend/src/utils/notificationMeta.js`、`frontend/src/utils/aiConfigRules.js`、`frontend/src/utils/paramRules.js` + 三个 `.test.js`

- [ ] **Step 1: 写失败测试**

```js
// notificationMeta.test.js
import { describe, expect, it } from 'vitest'
import { NOTIFICATION_TABS, typeLabelOf } from './notificationMeta'

describe('utils/notificationMeta', () => {
  it('类型标签齐全', () => {
    expect(typeLabelOf('comment')).toBe('评论')
    expect(typeLabelOf('like')).toBe('点赞')
    expect(typeLabelOf('audit')).toBe('审核结果')
    expect(typeLabelOf('unknown')).toBe('系统')
  })
  it('Tab 分组:互动含 comment/reply,点赞含 like/favorite,审核含 audit/report', () => {
    expect(NOTIFICATION_TABS.map((t) => t.value)).toEqual(['', 'interact', 'like', 'audit'])
    expect(NOTIFICATION_TABS[1].matches).toEqual(['comment', 'reply'])
    expect(NOTIFICATION_TABS[2].matches).toEqual(['like', 'favorite'])
    expect(NOTIFICATION_TABS[3].matches).toEqual(['audit', 'report'])
  })
})
```

```js
// aiConfigRules.test.js
import { describe, expect, it } from 'vitest'
import { validateAiConfig } from './aiConfigRules'

describe('utils/aiConfigRules', () => {
  it('阈值 0.1-1.0', () => {
    expect(validateAiConfig({ auditThreshold: 0.05 })).toContain('阈值')
    expect(validateAiConfig({ auditThreshold: 1.1 })).toContain('阈值')
    expect(validateAiConfig({ auditThreshold: 0.7 })).toEqual([])
  })
  it('识别超时 1000-10000,回复超时 1000-15000', () => {
    expect(validateAiConfig({ auditTimeoutMs: 999 }).join()).toContain('识别超时')
    expect(validateAiConfig({ auditTimeoutMs: 10001 }).join()).toContain('识别超时')
    expect(validateAiConfig({ replyTimeoutMs: 15001 }).join()).toContain('回复超时')
    expect(validateAiConfig({ auditTimeoutMs: 5000, replyTimeoutMs: 8000 })).toEqual([])
  })
  it('日限额 0-10000;模板 ≤5 条且每条 ≤100 字', () => {
    expect(validateAiConfig({ replyDailyLimit: -1 }).join()).toContain('日限额')
    expect(validateAiConfig({ replyDailyLimit: 10001 }).join()).toContain('日限额')
    expect(validateAiConfig({ fallbackTemplates: Array.from({ length: 6 }, () => 'x') }).join()).toContain('模板')
    expect(validateAiConfig({ fallbackTemplates: ['x'.repeat(101)] }).join()).toContain('100 字')
    expect(validateAiConfig({ fallbackTemplates: ['x'.repeat(100), 'y'] })).toEqual([])
  })
})
```

```js
// paramRules.test.js
import { describe, expect, it } from 'vitest'
import { buildParamsPayload, validateLimit, validateParams } from './paramRules'

describe('utils/paramRules', () => {
  it('validateLimit:1-1000(0 与负数与超大值拒绝)', () => {
    expect(validateLimit(0).length).toBe(1)
    expect(validateLimit(-1).length).toBe(1)
    expect(validateLimit(1001).length).toBe(1)
    expect(validateLimit(1)).toEqual([])
    expect(validateLimit(1000)).toEqual([])
    expect(validateLimit(null)).toEqual([]) // 未填 = 不校验
  })
  it('validateParams:defaultTtl 须在 ttlOptions 内,ttlOptions 须含 0', () => {
    expect(validateParams({ ttlOptions: [3600, 0], defaultTtl: 86400 }).join()).toContain('默认')
    expect(validateParams({ ttlOptions: [3600], defaultTtl: 3600 }).join()).toContain('永久')
    expect(validateParams({ ttlOptions: [3600, 0], defaultTtl: 3600 })).toEqual([])
  })
  it('buildParamsPayload 只提交与初始快照不同的字段(部分更新语义)', () => {
    const initial = { defaultTtl: 86400, postRateLimit: { perHour: 10, perDay: 30 }, commentRateLimit: { perHour: 30 } }
    const form = { defaultTtl: 604800, postRateLimit: { perHour: 10, perDay: 30 }, commentRateLimit: { perHour: 30 } }
    expect(buildParamsPayload(form, initial)).toEqual({ defaultTtl: 604800 })
    const form2 = { ...initial, commentRateLimit: { perHour: 50 } }
    expect(buildParamsPayload(form2, initial)).toEqual({ commentRateLimit: { perHour: 50 } })
    expect(buildParamsPayload({ ...initial }, initial)).toEqual({})
  })
})
```

- [ ] **Step 2: 运行确认失败** → 三个文件 FAIL。
- [ ] **Step 3: 实现**

```js
// utils/notificationMeta.js —— 契约 3.7.1 type 枚举
const TYPE_LABELS = { comment: '评论', reply: '回复', like: '点赞', favorite: '收藏', audit: '审核结果', report: '举报处理', system: '系统' }
export const NOTIFICATION_TABS = [
  { value: '', label: '全部', matches: null },
  { value: 'interact', label: '评论互动', matches: ['comment', 'reply'] },
  { value: 'like', label: '点赞收藏', matches: ['like', 'favorite'] },
  { value: 'audit', label: '审核与举报', matches: ['audit', 'report'] },
]
export function typeLabelOf(type) { return TYPE_LABELS[type] || '系统' }
```

```js
// utils/aiConfigRules.js —— 契约 3.10.4 各字段上下界
export function validateAiConfig({ auditThreshold, auditTimeoutMs, replyTimeoutMs, replyDailyLimit, fallbackTemplates }) {
  const errors = []
  if (auditThreshold != null && (auditThreshold < 0.1 || auditThreshold > 1.0)) errors.push('阈值须在 0.1-1.0 之间')
  if (auditTimeoutMs != null && (auditTimeoutMs < 1000 || auditTimeoutMs > 10000)) errors.push('识别超时须在 1000-10000ms 之间')
  if (replyTimeoutMs != null && (replyTimeoutMs < 1000 || replyTimeoutMs > 15000)) errors.push('回复超时须在 1000-15000ms 之间')
  if (replyDailyLimit != null && (replyDailyLimit < 0 || replyDailyLimit > 10000)) errors.push('日限额须在 0-10000 之间')
  if (fallbackTemplates != null) {
    if (fallbackTemplates.length > 5) errors.push('模板最多 5 条')
    if (fallbackTemplates.some((t) => (t || '').length > 100)) errors.push('每条模板不超过 100 字')
  }
  return errors
}
```

```js
// utils/paramRules.js —— 契约 3.11.5
export function validateLimit(v) {
  if (v == null || v === '') return []
  const n = Number(v)
  if (!Number.isFinite(n) || n < 1 || n > 1000) return ['限流值须在 1-1000 之间']
  return []
}
export function validateParams({ ttlOptions, defaultTtl }) {
  const errors = []
  if (ttlOptions != null) {
    if (!ttlOptions.includes(0)) errors.push('TTL 档位必须包含 0(永久)')
    if (defaultTtl != null && !ttlOptions.includes(defaultTtl)) errors.push('默认 TTL 必须属于 TTL 档位')
  }
  return errors
}
// 部分更新语义:只提交与初始快照不同的字段
function stable(v) { return JSON.stringify(v) }
export function buildParamsPayload(form, initial) {
  const payload = {}
  for (const key of Object.keys(form)) {
    if (stable(form[key]) !== stable(initial[key])) payload[key] = form[key]
  }
  return payload
}
```

- [ ] **Step 4: 运行确认通过** → `npm test` 全绿。
- [ ] **Step 5: 提交** → `git add frontend/src/utils/ && git commit -m "feat: 通知/AI 配置/参数纯函数(阶段五任务 2)"`

---

### Task 3: mock 扩展

**Files:** Modify `frontend/src/mock/db.js`、`frontend/src/mock/adapter.js`

- [ ] **Step 1: db.js 追加**

```js
export const mockReports = [] // {reportId, targetType, targetId, reasonCode, reasonName, reasonDetail, evidenceUrls, status, handleResult, handledAt, createdAt, mine}
export const reportReasonsMock = [
  { code: 'bullying', name: '网络霸凌/骚扰', priority: 'urgent' },
  { code: 'abuse', name: '人身攻击/辱骂', priority: 'high' },
  { code: 'porn', name: '色情低俗', priority: 'high' },
  { code: 'rumor', name: '虚假信息/谣言', priority: 'high' },
  { code: 'politics', name: '涉政违法', priority: 'urgent' },
  { code: 'privacy', name: '泄露他人隐私', priority: 'urgent' },
  { code: 'self_harm', name: '自伤/自杀倾向', priority: 'urgent', crisisIntervention: true },
  { code: 'ad', name: '广告营销', priority: 'medium' },
  { code: 'other', name: '其他', priority: 'medium' },
]
export const mockNotifications = [
  { notificationId: 9001, type: 'like', title: '5 人赞了你的树洞', content: '', targetType: 'post', targetId: 201, isRead: false, createdAt: iso(-10 * 60000) },
  { notificationId: 9002, type: 'comment', title: '有人回复了你的树洞', content: '', targetType: 'post', targetId: 201, isRead: false, createdAt: iso(-60 * 60000) },
  { notificationId: 9003, type: 'audit', title: '你的内容已被限制展示', content: '原因:包含人身攻击内容。如有异议可提交申诉。', targetType: 'post', targetId: 1008, isRead: true, createdAt: iso(-3 * 3600000) },
]
export const mockAiLabels = [
  { labelId: 7001, targetType: 'post', targetId: 208, displayName: '清晨的慢车', contentPreview: '低价出售考研资料,加微信 xxxx', provider: 'deepseek/1.0', riskScore: 0.87, labels: [{ label: 'ad', score: 0.87 }], emotionGuess: null, emotionSource: 'user', isFalsePositive: false, createdAt: iso(-1 * 3600000) },
  { labelId: 7002, targetType: 'post', targetId: 209, displayName: '今晚的橘猫', contentPreview: '考试周求组队复习', provider: 'deepseek/1.0', riskScore: 0.21, labels: [{ label: 'negative_emotion', score: 0.21 }], emotionGuess: null, emotionSource: 'user', isFalsePositive: false, createdAt: iso(-2 * 3600000) },
]
export const mockAiConfig = { auditEnabled: true, auditThreshold: 0.7, auditTimeoutMs: 5000, replyEnabled: true, replyTimeoutMs: 8000, replyDailyLimit: 200, provider: 'deepseek/1.0', apiKeyConfigured: false, fallbackTemplates: ['看到你的分享了,希望你能好受一些。', '谢谢你愿意说出来,我们都在。'] }
export const mockUsers = [
  { userId: 1, phone: '138****0001', school: '演示大学', role: 'admin', status: 'normal', banUntil: null, banReason: null, postCount: 3, violationCount: 0, createdAt: iso(-30 * 86400000) },
  { userId: 3, phone: '138****0003', school: '演示大学', role: 'user', status: 'normal', banUntil: null, banReason: null, postCount: 5, violationCount: 1, createdAt: iso(-20 * 86400000) },
  { userId: 4, phone: '139****5053', school: '演示大学', role: 'user', status: 'muted', banUntil: iso(3 * 86400000), banReason: '多次发布人身攻击内容', postCount: 1, violationCount: 2, createdAt: iso(-2 * 86400000) },
]
export const mockParams = { ttlOptions: [3600, 21600, 86400, 604800, 0], defaultTtl: 86400, postRateLimit: { perHour: 10, perDay: 30 }, commentRateLimit: { perHour: 30 }, reportRateLimit: { perHour: 30 }, searchRateLimit: { perMinute: 30 }, uploadRateLimit: { perHour: 30 }, regenerateLimit: { perMinute: 20 }, aiAuditThreshold: 0.7 }
```

- [ ] **Step 2: adapter.js 路由追加**(404 兜底前)

```js
  // ===== 举报(3.6) =====
  if (url === '/reports/reasons' && method === 'get') { const err = requireLogin(auth); if (err) return err; return ok(reportReasonsMock) }
  if (url === '/reports' && method === 'post') {
    const err = requireLogin(auth); if (err) return err
    const reason = reportReasonsMock.find((r) => r.code === body.reasonCode)
    if (!reason) return fail(10001, '举报理由非法')
    if (mockReports.some((r) => r.targetType === body.targetType && r.targetId === body.targetId && r.mine)) return fail(20004, '你已举报过该内容')
    const id = (mockReports[mockReports.length - 1]?.reportId || 300) + 1
    const merged = mockReports.some((r) => r.targetType === body.targetType && r.targetId === body.targetId)
    mockReports.push({ reportId: id, targetType: body.targetType, targetId: body.targetId, reasonCode: body.reasonCode, reasonName: reason.name, reasonDetail: body.reasonDetail || '', evidenceUrls: body.evidenceUrls || [], status: 'pending', handleResult: null, handledAt: null, createdAt: iso(0), mine: true })
    const data = { reportId: id, status: 'pending', merged }
    if (body.reasonCode === 'self_harm') data.crisisIntervention = true
    return ok(data)
  }
  if (url === '/reports/mine' && method === 'get') {
    const err = requireLogin(auth); if (err) return err
    let mine = mockReports.filter((r) => r.mine)
    if (params.status) mine = mine.filter((r) => r.status === params.status)
    const page = paginateByIdDesc(mine.map((r) => ({ ...r, id: r.reportId })), cursor, size)
    const list = page.list.map((r) => ({ reportId: r.reportId, targetType: r.targetType, targetId: r.targetId, reasonCode: r.reasonCode, reasonName: r.reasonName, status: r.status, statusName: { pending: '处理中', valid: '举报成立', invalid: '举报不成立', duplicate: '重复举报' }[r.status] || r.status, handleResult: r.handleResult, handledAt: r.handledAt, createdAt: r.createdAt }))
    return ok({ list, nextCursor: page.nextCursor, hasMore: page.hasMore })
  }

  // ===== 通知(3.7) =====
  if (url === '/notifications' && method === 'get') {
    const err = requireLogin(auth); if (err) return err
    let list = mockNotifications
    if (params.type) list = list.filter((n) => n.type === params.type)
    const page = paginateByIdDesc(list.map((n) => ({ ...n, id: n.notificationId })), cursor, size)
    return ok({ list: page.list, nextCursor: page.nextCursor, hasMore: page.hasMore })
  }
  if (url === '/notifications/unread-count' && method === 'get') {
    const err = requireLogin(auth); if (err) return err
    return ok({ unreadCount: mockNotifications.filter((n) => !n.isRead).length })
  }
  const readMatch = url.match(/^\/notifications\/(\d+)\/read$/)
  if (readMatch && method === 'put') {
    const err = requireLogin(auth); if (err) return err
    const n = mockNotifications.find((x) => x.notificationId === Number(readMatch[1]))
    if (!n) return fail(10004, '通知不存在')
    n.isRead = true
    return ok(null)
  }
  if (url === '/notifications/read-all' && method === 'put') {
    const err = requireLogin(auth); if (err) return err
    const updated = mockNotifications.filter((n) => !n.isRead)
    updated.forEach((n) => { n.isRead = true })
    return ok({ updatedCount: updated.length })
  }

  // ===== AI(3.10) =====
  if (url === '/ai/labels' && method === 'get') {
    const err = requireLogin(auth); if (err) return err
    let list = mockAiLabels
    if (params.minScore != null) list = list.filter((l) => l.riskScore >= Number(params.minScore))
    if (params.maxScore != null) list = list.filter((l) => l.riskScore <= Number(params.maxScore))
    if (params.falsePositive != null) list = list.filter((l) => String(l.isFalsePositive) === String(params.falsePositive))
    const page = paginateByIdDesc(list.map((l) => ({ ...l, id: l.labelId, anonymousIdentityId: 88 })), cursor, size)
    return ok({ list: page.list, nextCursor: page.nextCursor, hasMore: page.hasMore })
  }
  const fpMatch = url.match(/^\/ai\/labels\/(\d+)\/false-positive$/)
  if (fpMatch && method === 'put') {
    const err = requireLogin(auth); if (err) return err
    const l = mockAiLabels.find((x) => x.labelId === Number(fpMatch[1]))
    if (!l) return fail(10004, '记录不存在')
    l.isFalsePositive = body.falsePositive
    return ok(null)
  }
  if (url === '/ai/config' && method === 'get') { const err = requireLogin(auth); if (err) return err; return ok({ ...mockAiConfig }) }
  if (url === '/ai/config' && method === 'put') { const err = requireLogin(auth); if (err) return err; Object.assign(mockAiConfig, body); return ok(null) }

  // ===== 用户管理(3.11.1/3.11.2) =====
  if (url === '/admin/users' && method === 'get') {
    const err = requireLogin(auth); if (err) return err
    let list = mockUsers
    if (params.phone) list = list.filter((u) => u.phone === params.phone || params.phone.length !== 11)
    if (params.status) list = list.filter((u) => u.status === params.status)
    if (params.role) list = list.filter((u) => u.role === params.role)
    const pageNum = Math.max(Number(params.page) || 1, 1)
    const pageSize = Math.min(Number(params.size) || 20, 100)
    const start = (pageNum - 1) * pageSize
    return ok({ list: list.slice(start, start + pageSize), total: list.length, page: pageNum, size: pageSize })
  }
  const userStatusMatch = url.match(/^\/admin\/users\/(\d+)\/status$/)
  if (userStatusMatch && method === 'put') {
    const err = requireLogin(auth); if (err) return err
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
  if (url === '/admin/params' && method === 'get') { const err = requireLogin(auth); if (err) return err; return ok({ ...mockParams }) }
  if (url === '/admin/params' && method === 'put') { const err = requireLogin(auth); if (err) return err; Object.assign(mockParams, body); return ok(null) }
```

- [ ] **Step 3: 测试 + 构建** → `npm test && npm run build` 全绿。
- [ ] **Step 4: 提交** → `git add frontend/src/mock/ && git commit -m "feat: mock 举报/通知/AI/用户/参数路由(阶段五任务 3)"`

---

### Task 4: 举报组件链

**Files:**
- Modify: `frontend/src/components/ImageUpload.vue`(`max` prop,默认 9)
- Create: `frontend/src/components/ReportReasonPicker.vue`、`frontend/src/components/ReportDialog.vue`
- Modify: `frontend/src/views/post/PostDetail.vue`(举报按钮接通 + AiReplyBubble 留待 Task 6,先保持内联)

- [ ] **Step 1: ImageUpload 加 max**

```js
const props = defineProps({
  modelValue: { type: Array, default: () => [] },
  max: { type: Number, default: 9 },
})
// 模板: v-if="modelValue.length < max" ;handleChange 内 `props.modelValue.length >= props.max` 提示 `最多上传 ${props.max} 张图片`
```

- [ ] **Step 2: ReportReasonPicker**

```vue
<template>
  <div class="reason-picker">
    <button
      v-for="r in reasons"
      :key="r.code"
      type="button"
      class="reason-option tap-target"
      :class="{ active: modelValue === r.code, urgent: priorityMeta(r.priority).type === 'danger' }"
      @click="emit('update:modelValue', r.code)"
    >
      {{ r.name }}
    </button>
  </div>
</template>
<script setup>
import { onMounted, ref } from 'vue'
import { getReportReasons } from '@/api/report'
import { priorityMeta } from '@/utils/auditUtils'
const props = defineProps({ modelValue: { type: String, default: '' } })
const emit = defineEmits(['update:modelValue'])
const reasons = ref([])
onMounted(async () => { reasons.value = await getReportReasons() })
</script>
<!-- urgent class: 红色边框+红字(高危理由视觉提示) -->
```

- [ ] **Step 3: ReportDialog**

```js
// props: modelValue(Boolean 可见性), targetType, targetId;emit update:modelValue, submitted
const reasonCode = ref('')
const reasonDetail = ref('')
const evidenceUrls = ref([])
const submitting = ref(false)
const crisis = ref(false) // self_harm 危机干预:展示援助资源,不限制内容

const CRISIS_TEXT = '如果你或身边的人正面临心理危机,可拨打全国心理援助热线 12356,或联系学校心理中心。我们不会限制这条内容,只希望你能得到帮助。'

async function submit() {
  if (!reasonCode.value) return ElMessage.warning('请选择举报理由')
  submitting.value = true
  try {
    const res = await submitReport({ targetType: props.targetType, targetId: props.targetId, reasonCode: reasonCode.value, reasonDetail: reasonDetail.value || undefined, evidenceUrls: evidenceUrls.value.map((i) => i.url) })
    if (res.crisisIntervention) { crisis.value = true } // self_harm:危机干预展示
    else { ElMessage.success(res.merged ? '举报已受理(与他人举报合并处理)' : '举报已受理'); emit('update:modelValue', false) }
    emit('submitted')
  } finally { submitting.value = false }
}
```

模板:`el-dialog`:理由选择器(ReportReasonPicker)+ 补充说明 textarea(500 字)+ 证据上传 `<ImageUpload v-model="evidenceUrls" :max="3" />`(提示:最多 3 张)+ 提交按钮。`crisis` 时显示危机提示卡(CRISIS_TEXT)+「知道了」按钮关闭。选 self_harm 时在理由下方直接展示危机提示文案(不限制内容,BR-052)。

- [ ] **Step 4: PostDetail 接通**

```js
import ReportDialog from '@/components/ReportDialog.vue'
const reportVisible = ref(false)
// 举报按钮: :disabled 移除, @click="reportVisible = true"
// 模板底部 <ReportDialog v-model="reportVisible" target-type="post" :target-id="post.postId" />
```

- [ ] **Step 5: 构建** → `npm test && npm run build`。
- [ ] **Step 6: 提交** → `git add frontend/src/components/ frontend/src/views/post/PostDetail.vue && git commit -m "feat: 举报弹窗链(理由选择器/弹窗/证据上传限 3 张)+ 详情页接通(阶段五任务 4)"`

---

### Task 5: 我的举报 + 通知中心 + 角标

**Files:**
- Create: `frontend/src/views/report/MyReports.vue`、`frontend/src/views/user/NotificationsView.vue`
- Modify: `frontend/src/stores/notification.js`、`frontend/src/layouts/UserLayout.vue`(铃铛角标)、`frontend/src/router/index.js`(两个路由)

- [ ] **Step 1: store 扩展**

```js
import { defineStore } from 'pinia'
import { getUnreadCount } from '@/api/notification'

export const useNotificationStore = defineStore('notification', {
  state: () => ({ unreadCount: 0 }),
  actions: {
    setUnread(n) { this.unreadCount = n },
    clear() { this.unreadCount = 0 },
    async fetchUnread() {
      try { this.unreadCount = (await getUnreadCount()).unreadCount } catch { /* request 层已 toast */ }
    },
    decrement() { if (this.unreadCount > 0) this.unreadCount -= 1 }, // 乐观更新,下次 fetch 校准
  },
})
```

- [ ] **Step 2: MyReports.vue**

```js
// useCursorList + status tabs(''/pending/valid/invalid/duplicate)
// 每条卡片:reasonName + 目标(targetType#targetId) + 时间 + statusName(tag: pending warning/valid success/invalid info/duplicate info)
// handleResult 有值时展示「处理结论:{handleResult}」(不含被举报方细节,契约 3.6.3)
// 空态 EmptyState「还没有举报记录」
```

- [ ] **Step 3: NotificationsView.vue**

```js
// tabs = NOTIFICATION_TABS;feed = useCursorList(({cursor,size}) => getNotifications({ type: tab 对应单 type 或分组? 契约 type 单值筛;Tab 分组在前端过滤:拉全部,本地按 matches 过滤 — 但游标分页与本地过滤冲突!解决:分组 Tab 用后端单值?后端 type 是单值。
// 裁定:Tab 分组改为后端可筛的单值集合无法一次表达 → 简化:Tab 为「全部/评论/点赞/审核」单值(comment/like/audit),与后端 type 一致;NOTIFICATION_TABS 的 matches 仅用于标签映射。计划偏差裁决记账。
// 每条:未读圆点 + typeLabelOf + title + content(有则显) + 时间;点击 → markNotificationRead(id) + store.decrement() + 有 targetId 时跳 /posts/{targetId}
// 「全部已读」按钮 → markAllNotificationsRead() → updatedCount toast + store.setUnread(0) + 刷新列表
```

- [ ] **Step 4: UserLayout 铃铛**

```js
// 顶栏 top-right 加(登录时):
// <router-link to="/notifications" class="bell tap-target" title="通知">
//   <el-badge :value="notificationStore.unreadCount" :hidden="notificationStore.unreadCount === 0" :max="99"><el-icon :size="18"><Bell /></el-icon></el-badge>
// </router-link>
// script: import { useNotificationStore } from '@/stores/notification'; import { Bell } from '@element-plus/icons-vue'
// const notificationStore = useNotificationStore()
// onMounted: 登录时 notificationStore.fetchUnread()
```

- [ ] **Step 5: 路由**(UserLayout children 加)

```js
{ path: 'notifications', name: 'Notifications', component: () => import('@/views/user/NotificationsView.vue'), meta: { title: '通知中心', requiresAuth: true } },
{ path: 'my-reports', name: 'MyReports', component: () => import('@/views/report/MyReports.vue'), meta: { title: '我的举报', requiresAuth: true } },
```

- [ ] **Step 6: 构建 + 提交** → `npm test && npm run build`;commit `"feat: 我的举报 + 通知中心 + 顶栏角标(阶段五任务 5)"`

---

### Task 6: AI 三件套(AiReplyBubble / AiConfig / AiLabels)

**Files:**
- Create: `frontend/src/components/AiReplyBubble.vue`、`frontend/src/views/admin/AiConfig.vue`、`frontend/src/views/admin/AiLabels.vue`
- Modify: `frontend/src/views/post/PostDetail.vue`(内联 AI 块替换为组件)、`frontend/src/router/index.js`(`/admin/ai-labels`,roles auditor+admin)

- [ ] **Step 1: AiReplyBubble(法定义务组件)**

```vue
<template>
  <div class="ai-reply">
    <p class="ai-content">{{ reply.content }}</p>
    <!-- FR-AI-005:必须渲染 aiDisclosureText(法定义务);空值兜底,宁可重复也不漏标 -->
    <span class="ai-badge">{{ reply.aiDisclosureText || '本回复由 AI 生成' }}</span>
  </div>
</template>
<script setup>
defineProps({ reply: { type: Object, required: true } }) // {content, isAiGenerated, aiDisclosureText}
</script>
```

样式沿用 PostDetail 既有 `.ai-reply` 风格(虚线边框 + 徽标)。PostDetail:`<AiReplyBubble v-if="post.aiReply" :reply="post.aiReply" />` 替换原内联块,删掉原 `.ai-reply` 样式与 aiReply 模板。

- [ ] **Step 2: AiConfig.vue**

```js
// 载入:getAiConfig();表单字段:auditEnabled/replyEnabled 开关、auditThreshold(el-slider 0.1-1.0 step 0.05 + 数字)、auditTimeoutMs/replyTimeoutMs/replyDailyLimit(el-input-number)、fallbackTemplates(动态行:数组 + 增删按钮,≤5)
// 展示:provider、apiKeyConfigured(「已配置/未配置」,绝无 key 内容)
// 保存:validateAiConfig 全过 → updateAiConfig(全量提交) → 成功 toast
// 页面顶部提示条:「关闭 AI 后不影响核心功能(发帖/审核/举报全部正常)」
```

- [ ] **Step 3: AiLabels.vue**

```js
// useCursorList(getAiLabels with minScore/maxScore/falsePositive 筛选);筛选行:minScore/maxScore 输入 + 「只看误判」checkbox → reload
// 每条:displayName + contentPreview + riskScore(el-progress 或 tag) + labels 标签 + emotionSource(user/ai) + 误判标记 el-switch(markAiFalsePositive,可取消) + isFalsePositive tag「误判」
// 零身份字段:只渲染契约字段
```

- [ ] **Step 4: 路由** admin children 加

```js
{ path: 'ai-labels', name: 'AiLabels', component: () => import('@/views/admin/AiLabels.vue'), meta: { title: 'AI 识别结果', requiresAuth: true, roles: ['auditor', 'admin'] } },
```

AdminLayout 菜单加(审核队列旁,`v-if="userStore.isStaff"` 区外?菜单项放审核队列下,auditor 可见):

```html
<el-menu-item index="/admin/ai-labels">AI 识别结果</el-menu-item>
```

- [ ] **Step 5: 构建 + 提交** → `npm test && npm run build`;commit `"feat: AI 回复气泡(强制标识)+ AI 配置页 + AI 识别结果页(阶段五任务 6)"`

---

### Task 7: 用户管理 + 参数配置

**Files:**
- Create: `frontend/src/views/admin/UserManage.vue`、`frontend/src/views/admin/ParamConfig.vue`

- [ ] **Step 1: UserManage.vue**

```js
// 筛选:phone(前端校验 11 位再提交,契约精确匹配)、status/role 下拉;el-table:userId/phone(后端已脱敏,直接展示)/school/role/status tag/banUntil/banReason/postCount/violationCount/操作
// 处置弹窗:radio normal/muted/limited/banned;muted|banned → banDays(el-input-number 0-365,0=永久,提示);reason 必填 textarea;二次确认 ElMessageBox.confirm(「确认将用户 #x 处置为 muted 7 天?此操作会告知用户并记入操作日志」)
// 提交 updateUserStatus;成功刷新;10003(处置管理员)由 request 层 toast
```

- [ ] **Step 2: ParamConfig.vue**

```js
// 载入 getParams → form(全字段);defaultTtl 下拉(选项=ttlOptions,label=ttlLabelOf);ttlOptions 只读展示(说明:档位由管理员维护);
// 各限流 el-input-number(1-1000):postRateLimit.perHour/perDay、commentRateLimit.perHour、reportRateLimit.perHour、searchRateLimit.perMinute、uploadRateLimit.perHour、regenerateLimit.perMinute;aiAuditThreshold
// 保存:validateLimit + validateParams 全过 → ElMessageBox.confirm「限流阈值影响全站用户,确认保存?」→ updateParams(buildParamsPayload(form, initial)) → 空 payload 时提示「没有改动」→ 成功 toast + initial 更新
```

- [ ] **Step 3: 构建 + 提交** → `npm test && npm run build`;commit `"feat: 用户管理页 + 参数配置页(阶段五任务 7)"`

---

### Task 8: 验证 + 文档 + 推送

- [ ] **Step 1:** `npm test && npm run build` + dist mock 检查(数量 0)
- [ ] **Step 2: 真实联调**(后端 worktree + 5175 在跑;AI Key 缺失,只验降级路径):

```bash
# 1) 举报:理由列表(9 条含 priority)-> user 提交举报(目标=某帖)-> 再次同人同目标 -> 20004 -> GET /reports/mine
# 2) self_harm:提交 self_harm 理由 -> 响应含 crisisIntervention -> 帖子状态仍 published(不限制)
# 3) 通知:user 对 1009 点赞?通知是给"作者"的 — 用 seed user(作者)收通知:用另一账号评论/点赞 seed 帖 -> seed 登录看未读数>0 -> 单条已读 -> 全部已读 -> 未读数 0
# 4) AI 配置:GET(阈值 0.7)-> PUT auditEnabled=false -> GET 确认 -> 发帖正常(AI 关闭不影响核心链路)-> 恢复 true
# 5) 用户管理:GET /admin/users(脱敏)-> 对普通用户 muted 7 天 -> 该用户发帖 10007 -> 解禁 normal -> 尝试处置 admin -> 10003
# 6) 参数:GET -> PUT postRateLimit.perHour=1 -> 连发两帖第二帖 20001 -> 恢复 10
# 7) AI labels:GET /ai/labels(库里 AI 识别记录可能为空,若空记录「无数据」为正常)
```

- [ ] **Step 3: 文档**:修改记录 8 + `2026-11-09-阶段五联调验证记录.md`(逐项结果 + AI 降级口径说明)。
- [ ] **Step 4: 提交 + 推送**。

---

## 自检记录

- **Spec 覆盖**:§2 表 1-8 → Task 1-8;§3 决策 1→Task 6、2→Task 4、3→Task 5、4→Task 2/7、5/6→Task 3/8、7→Task 5;§4 验收 → Task 8;§5 边界无越界。✓
- **占位符扫描**:无 TBD。✓
- **类型一致性**:Task 1 Produces 与 Task 4/5/6/7 Consumes 一致;Task 2 Produces 与 Task 5/6/7 一致(`NOTIFICATION_TABS/typeLabelOf/validateAiConfig/buildParamsPayload/validateLimit/validateParams`)。✓
- **Review Focus 落位**:①→Task 6 组件 + 走查;②→Task 4 危机文案 + Task 8-2;③→Task 2 `buildParamsPayload` 单测;④→Task 5 store 乐观递减 + Task 8-3;⑤→Task 7 表单 + Task 8-5;⑥→Task 4 `max` prop;⑦→Task 4 理由来自接口。✓
- **计划内裁决预告**:Task 5 通知 Tab 分组改为后端单值(comment/like/audit)而非前端 matches 过滤(避免游标分页与本地过滤冲突)——执行时记账。
