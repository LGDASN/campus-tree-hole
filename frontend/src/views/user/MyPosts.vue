<template>
  <div class="content">
    <h3 class="page-title">我的树洞</h3>

    <div class="status-tabs">
      <el-tag
        v-for="tab in STATUS_TABS"
        :key="tab.value"
        :class="{ 'tab-active': status === tab.value }"
        round
        class="tap-target status-tab"
        @click="switchStatus(tab.value)"
      >
        {{ tab.label }}
      </el-tag>
    </div>

    <div v-loading="feed.loading.value" class="list">
      <div v-if="feed.error.value" class="list-failed">
        <p class="failed-text">加载失败，请检查网络后重试</p>
        <el-button class="tap-target" type="primary" @click="feed.reset()">重试</el-button>
      </div>

      <template v-else>
        <div v-for="post in feed.list.value" :key="post.postId">
          <div v-if="post.status === 'blocked'" class="blocked-hint">
            该内容因违规已被限制展示（仅自己可见）
          </div>
          <PostCard :post="post" />
        </div>
        <EmptyState v-if="!feed.loading.value && feed.list.value.length === 0" description="还没有发布过树洞" />
        <div ref="sentinel" class="list-sentinel">
          {{ feed.hasMore.value ? (feed.loadingMore.value ? '加载中…' : '上滑加载更多') : feed.list.value.length ? '没有更多了' : '' }}
        </div>
      </template>
    </div>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { getMyPosts } from '@/api/user'
import { useCursorList } from '@/composables/useCursorList'
import PostCard from '@/components/PostCard.vue'
import EmptyState from '@/components/EmptyState.vue'

const status = ref('') // '' = 全部
const STATUS_TABS = [
  { value: '', label: '全部' },
  { value: 'published', label: '已发布' },
  { value: 'pending', label: '审核中' },
  { value: 'blocked', label: '已屏蔽' },
]

const feed = useCursorList(({ cursor, size }) => getMyPosts({ status: status.value || undefined, cursor, size }), { size: 10 })

async function switchStatus(v) {
  if (status.value === v) return
  status.value = v
  await feed.reset()
}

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
.status-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 16px;
}

.status-tab {
  cursor: pointer;
  --el-tag-bg-color: var(--tag-bg);
  --el-tag-border-color: transparent;
  --el-tag-text-color: var(--text-2);
}

.tab-active {
  --el-tag-bg-color: var(--accent);
  --el-tag-text-color: var(--accent-contrast);
}

.blocked-hint {
  padding: 8px 12px;
  margin-bottom: 10px;
  border-radius: var(--radius-md);
  background: color-mix(in srgb, var(--accent) 10%, transparent);
  border: 1px solid color-mix(in srgb, var(--accent) 30%, transparent);
  color: var(--text-1);
  font-size: 12px;
}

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
