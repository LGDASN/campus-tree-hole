<template>
  <div class="content">
    <h3 class="page-title">我的评论</h3>

    <div v-loading="feed.loading.value" class="list">
      <div v-if="feed.error.value" class="list-failed">
        <p class="failed-text">加载失败，请检查网络后重试</p>
        <el-button class="tap-target" type="primary" @click="feed.reset()">重试</el-button>
      </div>

      <template v-else>
        <component
          :is="isPostGone(c.post?.status) ? 'div' : 'router-link'"
          v-for="c in feed.list.value"
          :key="c.commentId"
          :to="!isPostGone(c.post?.status) ? `/posts/${c.post.postId}` : undefined"
          class="comment-card"
          :class="{ gone: isPostGone(c.post?.status) }"
        >
          <p class="comment-content">{{ c.content }}</p>
          <p class="comment-post-snippet">
            {{ isPostGone(c.post?.status) ? goneReasonText(c.post?.status) : `来自:${c.post.contentSnippet || '（原帖暂无摘要）'}` }}
          </p>
          <div class="comment-meta">
            <span class="meta-name">{{ c.displayName }}</span>
            <el-tag v-if="c.status === 'pending'" size="small" type="warning" class="pending-tag">审核中</el-tag>
            <span class="meta-time">{{ timeAgo(c.createdAt) }}</span>
          </div>
        </component>

        <EmptyState v-if="!feed.loading.value && feed.list.value.length === 0" description="还没有发表过评论" />
        <div ref="sentinel" class="list-sentinel">
          {{ feed.hasMore.value ? (feed.loadingMore.value ? '加载中…' : '上滑加载更多') : feed.list.value.length ? '没有更多了' : '' }}
        </div>
      </template>
    </div>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { getMyComments } from '@/api/user'
import { useCursorList } from '@/composables/useCursorList'
import { goneReasonText, isPostGone } from '@/utils/postStatus'
import { timeAgo } from '@/utils/timeAgo'
import EmptyState from '@/components/EmptyState.vue'

// 契约 3.1.7:每条带帖子摘要;原帖销毁/删除时置灰且不可跳转
const feed = useCursorList(({ cursor, size }) => getMyComments({ cursor, size }), { size: 10 })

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

.comment-card {
  display: block;
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 14px 16px;
  margin-bottom: 12px;
  text-decoration: none;
  transition: transform 0.2s ease, border-color 0.2s ease;
}

.comment-card:hover {
  transform: translateY(-2px);
  border-color: var(--border-strong);
}

.comment-card.gone {
  opacity: 0.55;
  cursor: default;
  pointer-events: none;
}

.comment-content {
  margin: 0;
  font-size: 14px;
  line-height: 1.7;
  color: var(--text-1);
}

.comment-post-snippet {
  margin: 8px 0 0;
  font-size: 12px;
  color: var(--text-3);
}

.comment-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
}

.meta-name {
  font-size: 12px;
  color: var(--text-2);
  font-weight: 600;
}

.meta-time {
  margin-left: auto;
  font-size: 12px;
  color: var(--text-3);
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
