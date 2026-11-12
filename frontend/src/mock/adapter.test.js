import { describe, expect, it } from 'vitest'
import { mockAdapter } from './adapter'

const AUTH = { Authorization: 'Bearer mock-token' }
const call = async (method, url, { params, data, headers } = {}) =>
  (await mockAdapter({ method, url, params, data, headers })).data

describe('mock/adapter 我的评论分页', () => {
  it('nextCursor 为数字且第二页不重复(评审 Important #4:评论缺 id 导致游标恒 undefined)', async () => {
    const p1 = await call('get', '/user/comments', { params: { size: 2 }, headers: AUTH })
    expect(p1.code).toBe(0)
    expect(p1.data.hasMore).toBe(true)
    expect(typeof p1.data.nextCursor).toBe('number') // 修复前为 undefined

    const p2 = await call('get', '/user/comments', { params: { size: 2, cursor: p1.data.nextCursor }, headers: AUTH })
    const ids1 = p1.data.list.map((c) => c.commentId)
    const ids2 = p2.data.list.map((c) => c.commentId)
    expect(ids1.some((id) => ids2.includes(id))).toBe(false) // 翻页不重复
  })

  it('审核队列按优先级排序 urgent > high > medium(评审 Important #1,与 FIELD() 排序同语义)', async () => {
    const res = await call('get', '/audit/tasks', { params: { status: 'pending' }, headers: AUTH })
    expect(res.code).toBe(0)
    const priorities = res.data.list.map((t) => t.priority)
    expect(priorities).toEqual(['urgent', 'high', 'medium']) // 修复前是 [medium, high, urgent]
  })

  it('self_harm 举报返回 crisisIntervention + helpText(契约 3.6.2,阶段六 minor ⑨)', async () => {
    const res = await call('post', '/reports', { data: { targetType: 'post', targetId: 1, reasonCode: 'self_harm' }, headers: AUTH })
    expect(res.code).toBe(0)
    expect(res.data.crisisIntervention).toBe(true)
    expect(typeof res.data.helpText).toBe('string')
    expect(res.data.helpText.length).toBeGreaterThan(0)
  })

  // 注意:mock 词库 4 条全是 enabled=true(db.js),直接查 enabled=false 会空转断言;
  // 改为经接口关闭一条 → 验证命中 → 复原,真正钉住过滤语义
  it('GET /words 支持 enabled 筛选(阶段四 deferred 收口)', async () => {
    const before = await call('get', '/words', { params: { page: 1, size: 100 }, headers: AUTH })
    const target = before.data.list.find((w) => w.enabled)
    await call('put', `/words/${target.wordId}`, { data: { enabled: false }, headers: AUTH })
    const off = await call('get', '/words', { params: { enabled: false, page: 1, size: 100 }, headers: AUTH })
    expect(off.data.list.length).toBeGreaterThan(0)
    expect(off.data.list.every((w) => w.enabled === false)).toBe(true)
    expect(off.data.list.some((w) => w.wordId === target.wordId)).toBe(true)
    await call('put', `/words/${target.wordId}`, { data: { enabled: true }, headers: AUTH }) // 复原,防污染其他用例
    const restored = await call('get', '/words', { params: { enabled: false, page: 1, size: 100 }, headers: AUTH })
    expect(restored.data.list.length).toBe(0)
  })
})
