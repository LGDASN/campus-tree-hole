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
      // 保持现状，下次上滑重试
    } finally {
      loadingMore.value = false
    }
  }

  return { list, loading, loadingMore, hasMore, error, reset, loadMore }
}
