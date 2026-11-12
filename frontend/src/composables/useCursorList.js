import { ref } from 'vue'

// 游标分页 + 上滑加载公共逻辑（首页 / 我的三页复用）
// fetcher: ({ cursor, size }) => Promise<{ list, nextCursor, hasMore }>
export function useCursorList(fetcher, { size = 10 } = {}) {
  const list = ref([])
  const loading = ref(false)
  const loadingMore = ref(false)
  const hasMore = ref(false)
  const cursor = ref(null)
  const error = ref(false)

  // 代数计数器:reset 换筛选时,在途 loadMore 的过期结果一律丢弃,防止旧筛选混入新列表
  let generation = 0

  async function reset() {
    const gen = ++generation
    loading.value = true
    error.value = false
    try {
      const res = await fetcher({ cursor: null, size })
      if (gen !== generation) return // 已被更新的 reset 取代
      list.value = res.list || []
      cursor.value = res.nextCursor ?? null
      hasMore.value = !!res.hasMore
    } catch {
      if (gen === generation) error.value = true
    } finally {
      loadingMore.value = false // 本次 reset 使任何在途 loadMore 失效
      if (gen === generation) loading.value = false
    }
  }

  async function loadMore() {
    if (loadingMore.value || !hasMore.value || loading.value) return
    const gen = generation
    loadingMore.value = true
    try {
      const res = await fetcher({ cursor: cursor.value, size })
      if (gen !== generation) return // 期间发生过 reset,丢弃过期页
      list.value = [...list.value, ...(res.list || [])]
      cursor.value = res.nextCursor ?? null
      hasMore.value = !!res.hasMore
    } catch {
      // 保持现状，下次上滑重试
    } finally {
      if (gen === generation) loadingMore.value = false
    }
  }

  return { list, loading, loadingMore, hasMore, error, reset, loadMore }
}
