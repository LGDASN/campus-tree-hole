import { describe, expect, it, vi } from 'vitest'
import { useCursorList } from './useCursorList'

// 纯逻辑测试：注入 fetcher，不 mount 组件（vue ref 在 node 环境可直接用）
describe('composables/useCursorList', () => {
  it('reset 加载第一页，loadMore 续页，游标正确传递', async () => {
    const fetcher = vi
      .fn()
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
    const fetcher = vi
      .fn()
      .mockResolvedValueOnce({ list: [1], nextCursor: 1, hasMore: true }) // reset 用
      .mockImplementationOnce(() => new Promise((r) => { resolveFetch = r })) // loadMore 用
    const p = useCursorList(fetcher, { size: 2 })
    await p.reset()
    expect(p.hasMore.value).toBe(true)

    const first = p.loadMore()
    await p.loadMore() // 竞态：未结束时再次触发，应直接 return
    resolveFetch({ list: [], nextCursor: null, hasMore: false })
    await first
    expect(fetcher).toHaveBeenCalledTimes(2) // reset 一次 + loadMore 一次
  })

  it('失败置 error，reset 可恢复', async () => {
    const fetcher = vi
      .fn()
      .mockRejectedValueOnce(new Error('net'))
      .mockResolvedValueOnce({ list: [9], nextCursor: null, hasMore: false })
    const p = useCursorList(fetcher, { size: 2 })
    await p.reset()
    expect(p.error.value).toBe(true)
    await p.reset()
    expect(p.error.value).toBe(false)
    expect(p.list.value).toEqual([9])
  })

  it('reset 期间在途的 loadMore 结果被丢弃(防旧筛选结果混入新列表)', async () => {
    let resolveLoadMore
    const fetcher = vi
      .fn()
      .mockResolvedValueOnce({ list: [1], nextCursor: 1, hasMore: true }) // 第一次 reset
      .mockImplementationOnce(() => new Promise((r) => { resolveLoadMore = r })) // 在途 loadMore(旧筛选)
      .mockResolvedValueOnce({ list: ['A', 'B'], nextCursor: null, hasMore: false }) // 第二次 reset(新筛选)

    const p = useCursorList(fetcher, { size: 2 })
    await p.reset() // list=[1]
    const inflight = p.loadMore() // 旧筛选的下一页在途
    await p.reset() // 切换筛选 -> list=['A','B']
    resolveLoadMore({ list: [2], nextCursor: null, hasMore: false }) // 旧页姗姗来迟
    await inflight
    expect(p.list.value).toEqual(['A', 'B']) // 旧结果不得混入
    expect(p.hasMore.value).toBe(false)
  })
})
