<template>
  <div class="content">
    <h3 class="page-title">通知中心</h3>

    <div class="notify-toolbar">
      <div class="status-tabs">
        <el-tag
          v-for="tab in TABS"
          :key="tab.value"
          :class="{ 'tab-active': activeTab === tab.value }"
          round
          class="tap-target status-tab"
          @click="switchTab(tab.value)"
        >
          {{ tab.label }}
        </el-tag>
      </div>
      <el-button class="tap-target" size="small" :loading="readingAll" @click="readAll">
        全部已读
      </el-button>
    </div>

    <div v-loading="feed.loading.value" class="list">
      <div v-if="feed.error.value" class="list-failed">
        <p class="failed-text">加载失败，请检查网络后重试</p>
        <el-button class="tap-target" type="primary" @click="feed.reset()">重试</el-button>
      </div>

      <template v-else>
        <button
          v-for="n in feed.list.value"
          :key="n.notificationId"
          type="button"
          class="notify-card tap-target"
          :class="{ unread: !n.isRead }"
          @click="openNotification(n)"
        >
          <span class="unread-dot" v-if="!n.isRead"></span>
          <div class="notify-body">
            <div class="notify-head">
              <el-tag size="small" effect="plain">{{ typeLabelOf(n.type) }}</el-tag>
              <span class="notify-time">{{ timeAgo(n.createdAt) }}</span>
            </div>
            <p class="notify-title">{{ n.title }}</p>
            <p v-if="n.content" class="notify-content">{{ n.content }}</p>
          </div>
        </button>

        <EmptyState v-if="!feed.loading.value && feed.list.value.length === 0" description="还没有通知" />
        <div ref="sentinel" class="list-sentinel">
          {{ feed.hasMore.value ? (feed.loadingMore.value ? '加载中…' : '上滑加载更多') : feed.list.value.length ? '没有更多了' : '' }}
        </div>
      </template>
    </div>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getNotifications, markAllNotificationsRead, markNotificationRead } from '@/api/notification'
import { useCursorList } from '@/composables/useCursorList'
import { useNotificationStore } from '@/stores/notification'
import { typeLabelOf } from '@/utils/notificationMeta'
import { timeAgo } from '@/utils/timeAgo'
import EmptyState from '@/components/EmptyState.vue'

const router = useRouter()
const store = useNotificationStore()

// 契约 3.7.1 type 是单值筛选;Tab 与后端单值对齐(分组过滤会与游标分页冲突,见账本裁决)
const TABS = [
  { value: '', label: '全部' },
  { value: 'comment', label: '评论' },
  { value: 'like', label: '点赞' },
  { value: 'audit', label: '审核' },
]
const activeTab = ref('')

const feed = useCursorList(({ cursor, size }) => getNotifications({ type: activeTab.value || undefined, cursor, size }), { size: 10 })

async function switchTab(v) {
  if (activeTab.value === v) return
  activeTab.value = v
  await feed.reset()
}

async function openNotification(n) {
  if (!n.isRead) {
    try {
      await markNotificationRead(n.notificationId)
      n.isRead = true
      store.decrement() // 乐观更新角标,下次 fetch 校准
    } catch {
      // request 层已 toast
    }
  }
  if (n.targetType === 'post' && n.targetId) {
    router.push(`/posts/${n.targetId}`)
  }
}

const readingAll = ref(false)
async function readAll() {
  readingAll.value = true
  try {
    const res = await markAllNotificationsRead()
    store.setUnread(0)
    ElMessage.success(`已清理 ${res.updatedCount} 条未读`)
    await feed.reset()
  } finally {
    readingAll.value = false
  }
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
.notify-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}

.status-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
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

.list {
  min-height: 160px;
}

.notify-card {
  position: relative;
  display: flex;
  gap: 10px;
  width: 100%;
  text-align: left;
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  background: var(--surface);
  padding: 12px 16px;
  margin-bottom: 10px;
  cursor: pointer;
  transition: border-color 0.2s ease;
}

.notify-card:hover {
  border-color: var(--border-strong);
}

.notify-card.unread {
  border-color: color-mix(in srgb, var(--accent) 40%, transparent);
}

.unread-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--accent);
  margin-top: 6px;
  flex-shrink: 0;
}

.notify-body {
  flex: 1;
  min-width: 0;
}

.notify-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.notify-time {
  margin-left: auto;
  color: var(--text-3);
  font-size: 12px;
}

.notify-title {
  margin: 6px 0 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--text-1);
}

.notify-content {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--text-2);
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
