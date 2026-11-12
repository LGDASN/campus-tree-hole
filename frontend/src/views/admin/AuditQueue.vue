<template>
  <div class="audit-queue">
    <div class="toolbar">
      <el-select v-model="status" class="toolbar-item" style="width: 130px" @change="reload">
        <el-option value="pending" label="待处理" />
        <el-option value="processing" label="处理中" />
        <el-option value="done" label="已完成" />
      </el-select>
      <el-select v-model="source" class="toolbar-item" style="width: 130px" @change="reload">
        <el-option value="" label="全部来源" />
        <el-option value="word" label="敏感词" />
        <el-option value="report" label="举报" />
        <el-option value="ai" label="AI" />
      </el-select>
    </div>

    <div v-loading="feed.loading.value" class="queue-list">
      <div v-if="feed.error.value" class="list-failed">
        <p class="failed-text">加载失败，请检查网络后重试</p>
        <el-button class="tap-target" type="primary" @click="feed.reset()">重试</el-button>
      </div>

      <template v-else>
        <router-link
          v-for="t in feed.list.value"
          :key="t.taskId"
          :to="`/admin/audit/${t.taskId}`"
          class="task-card"
        >
          <div class="task-head">
            <el-tag :type="priorityMeta(t.priority).type" size="small" class="priority-tag">
              {{ priorityMeta(t.priority).label }}
            </el-tag>
            <el-tag v-if="t.source === 'word'" size="small" type="danger" effect="plain">敏感词</el-tag>
            <el-tag v-else-if="t.source === 'report'" size="small" type="warning" effect="plain">举报</el-tag>
            <el-tag v-else size="small" type="primary" effect="plain">AI</el-tag>
            <el-tag v-if="isDeadlinePassed(t.deadlineAt)" size="small" type="danger" effect="dark">已超时</el-tag>
            <span class="task-type">{{ t.targetType === 'post' ? '帖子' : '评论' }} #{{ t.targetId }}</span>
            <span class="task-time">{{ timeAgo(t.createdAt) }}</span>
          </div>
          <p class="task-preview">{{ t.displayName }}：{{ t.contentPreview }}</p>
          <div class="task-foot">
            <span v-if="t.reportCount > 0" class="report-count">{{ t.reportCount }} 人举报</span>
            <span v-if="t.machineScore != null" class="machine-score">AI 风险分 {{ t.machineScore }}</span>
            <span v-if="t.imageCount > 0" class="image-count">🖼 {{ t.imageCount }}</span>
          </div>
        </router-link>

        <EmptyState v-if="!feed.loading.value && feed.list.value.length === 0" description="审核队列已清空 🎉" />
        <div ref="sentinel" class="list-sentinel">
          {{ feed.hasMore.value ? (feed.loadingMore.value ? '加载中…' : '上滑加载更多') : feed.list.value.length ? '没有更多了' : '' }}
        </div>
      </template>
    </div>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { getAuditTasks } from '@/api/audit'
import { useCursorList } from '@/composables/useCursorList'
import { isDeadlinePassed, priorityMeta } from '@/utils/auditUtils'
import { timeAgo } from '@/utils/timeAgo'
import EmptyState from '@/components/EmptyState.vue'

// 契约 3.8.1:出参只含 anonymousIdentityId + displayName,绝不渲染真实身份(审核端零身份泄露)
const status = ref('pending')
const source = ref('')

const feed = useCursorList(({ cursor, size }) => getAuditTasks({ status: status.value || undefined, source: source.value || undefined, cursor, size }), { size: 20 })

async function reload() {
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
.toolbar {
  display: flex;
  gap: 10px;
  margin-bottom: 14px;
}

.queue-list {
  min-height: 200px;
}

.task-card {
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

.task-card:hover {
  transform: translateY(-2px);
  border-color: var(--border-strong);
}

.task-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.priority-tag {
  border-radius: 999px;
}

.task-type {
  color: var(--text-3);
  font-size: 12px;
}

.task-time {
  margin-left: auto;
  color: var(--text-3);
  font-size: 12px;
}

.task-preview {
  margin: 10px 0 6px;
  font-size: 14px;
  line-height: 1.7;
  color: var(--text-1);
  word-break: break-word;
}

.task-foot {
  display: flex;
  gap: 14px;
  font-size: 12px;
  color: var(--text-3);
}

.report-count {
  color: var(--accent);
  font-weight: 600;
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
