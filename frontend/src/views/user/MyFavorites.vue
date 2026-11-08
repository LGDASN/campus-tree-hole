<template>
  <div class="content">
    <h3 class="page-title">我的收藏</h3>

    <div v-loading="feed.loading.value" class="list">
      <div v-if="feed.error.value" class="list-failed">
        <p class="failed-text">加载失败，请检查网络后重试</p>
        <el-button class="tap-target" type="primary" @click="feed.reset()">重试</el-button>
      </div>

      <template v-else>
        <!-- 契约 3.1.8:字段与 3.4.4 首页一致,复用 PostCard -->
        <PostCard v-for="post in feed.list.value" :key="post.postId" :post="post" />
        <EmptyState v-if="!feed.loading.value && feed.list.value.length === 0" description="还没有收藏过树洞" />
        <div ref="sentinel" class="list-sentinel">
          {{ feed.hasMore.value ? (feed.loadingMore.value ? '加载中…' : '上滑加载更多') : feed.list.value.length ? '没有更多了' : '' }}
        </div>
      </template>
    </div>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { getMyFavorites } from '@/api/user'
import { useCursorList } from '@/composables/useCursorList'
import PostCard from '@/components/PostCard.vue'
import EmptyState from '@/components/EmptyState.vue'

const feed = useCursorList(({ cursor, size }) => getMyFavorites({ cursor, size }), { size: 10 })

const sentinel = ref(null)
let observer = null
onMounted(async () => {
  await feed.reset()
  observer = new IntersectionObserver((entries) => {
    if (entries[0].isIntersecting) feed.loadMore()
  }, { rootMargin: '200px' })
  if (sentinel.value) observer.observe(sentinel.value)
})
onBeforeUnmount(() => observer?.disconnect())
</script>

<style scoped>
.list {
  min-height: 160px;
}

.list-failed {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  padding: 40px 0;
}

.failed-text {
  color: var(--text-3);
  font-size: 13px;
}

.list-sentinel {
  text-align: center;
  color: var(--text-3);
  font-size: 12px;
  padding: 12px 0 4px;
}
</style>
