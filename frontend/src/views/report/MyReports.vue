<template>
  <div class="content">
    <h3 class="page-title">我的举报</h3>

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
        <div v-for="r in feed.list.value" :key="r.reportId" class="report-card">
          <div class="report-head">
            <el-tag size="small" type="danger" effect="plain">{{ r.reasonName }}</el-tag>
            <el-tag size="small" :type="statusTagType(r.status)">{{ r.statusName || r.status }}</el-tag>
            <span class="report-target">{{ r.targetType === 'post' ? '帖子' : '评论' }} #{{ r.targetId }}</span>
            <span class="report-time">{{ timeAgo(r.createdAt) }}</span>
          </div>
          <!-- 契约 3.6.3:处理结论只针对内容,不含被举报方处置细节 -->
          <p v-if="r.handleResult" class="handle-result">处理结论：{{ r.handleResult }}</p>
          <p v-if="r.handledAt" class="handled-time">处理于 {{ formatDateTime(r.handledAt) }}</p>
        </div>

        <EmptyState v-if="!feed.loading.value && feed.list.value.length === 0" description="还没有提交过举报" />
        <div ref="sentinel" class="list-sentinel">
          {{ feed.hasMore.value ? (feed.loadingMore.value ? '加载中…' : '上滑加载更多') : feed.list.value.length ? '没有更多了' : '' }}
        </div>
      </template>
    </div>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { getMyReports } from '@/api/report'
import { useCursorList } from '@/composables/useCursorList'
import { timeAgo } from '@/utils/timeAgo'
import { formatDateTime } from '@/utils/datetime'
import EmptyState from '@/components/EmptyState.vue'

const status = ref('')
const STATUS_TABS = [
  { value: '', label: '全部' },
  { value: 'pending', label: '处理中' },
  { value: 'valid', label: '举报成立' },
  { value: 'invalid', label: '举报不成立' },
  { value: 'duplicate', label: '重复举报' },
]

const statusTagTypes = { pending: 'warning', valid: 'success', invalid: 'info', duplicate: 'info' }
function statusTagType(s) {
  return statusTagTypes[s] || 'info'
}

const feed = useCursorList(({ cursor, size }) => getMyReports({ status: status.value || undefined, cursor, size }), { size: 10 })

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

.list {
  min-height: 160px;
}

.report-card {
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 14px 16px;
  margin-bottom: 12px;
}

.report-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.report-target {
  color: var(--text-3);
  font-size: 12px;
}

.report-time {
  margin-left: auto;
  color: var(--text-3);
  font-size: 12px;
}

.handle-result {
  margin: 10px 0 0;
  font-size: 13px;
  color: var(--text-1);
}

.handled-time {
  margin: 4px 0 0;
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
