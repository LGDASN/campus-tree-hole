<template>
  <div class="ai-labels">
    <div class="toolbar">
      <el-input v-model.trim="minScore" placeholder="最低分(0-1)" clearable class="toolbar-item" style="width: 130px" @keyup.enter="reload" @clear="reload" />
      <el-input v-model.trim="maxScore" placeholder="最高分(0-1)" clearable class="toolbar-item" style="width: 130px" @keyup.enter="reload" @clear="reload" />
      <el-checkbox v-model="onlyFalsePositive" @change="reload">只看已标记误判</el-checkbox>
    </div>

    <div v-loading="feed.loading.value" class="list">
      <div v-if="feed.error.value" class="list-failed">
        <p class="failed-text">加载失败，请检查网络后重试</p>
        <el-button class="tap-target" type="primary" @click="feed.reset()">重试</el-button>
      </div>

      <template v-else>
        <div v-for="l in feed.list.value" :key="l.labelId" class="label-card">
          <div class="label-head">
            <el-tag size="small" :type="l.riskScore >= 0.7 ? 'danger' : 'primary'">{{ l.riskScore }}</el-tag>
            <span class="label-name">{{ l.displayName }}</span>
            <span class="label-sub">{{ l.targetType === 'post' ? '帖子' : '评论' }} #{{ l.targetId }}</span>
            <el-tag v-if="l.isFalsePositive" size="small" type="warning" effect="dark">误判</el-tag>
            <span class="label-time">{{ timeAgo(l.createdAt) }}</span>
          </div>
          <p class="label-preview">{{ l.contentPreview }}</p>
          <div class="label-foot">
            <span v-for="(tag, i) in l.labels || []" :key="i" class="label-tag">{{ tag.label }} {{ tag.score }}</span>
            <span class="label-sub">情绪来源：{{ l.emotionSource === 'ai' ? 'AI 推断' : '用户手选' }}</span>
            <span class="label-sub">服务商：{{ l.provider }}</span>
            <span class="fp-switch">
              误判标记
              <el-switch
                :model-value="l.isFalsePositive"
                size="small"
                @change="(v) => toggleFalsePositive(l, v)"
              />
            </span>
            <!-- ⭐ 识别结果页过去只有"标记误判"，看到违规内容却无处处置。
                 现在一键跳到「内容处置」（帖子可在那边直接屏蔽/封号；评论仍需走审核任务）。 -->
            <el-button
              v-if="l.targetType === 'post'"
              class="tap-target"
              link
              type="primary"
              size="small"
              @click="goDispose(l.targetId)"
            >
              去处置
            </el-button>
          </div>
        </div>

        <EmptyState v-if="!feed.loading.value && feed.list.value.length === 0" description="没有 AI 识别记录" />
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
import { getAiLabels, markAiFalsePositive } from '@/api/ai'
import { useCursorList } from '@/composables/useCursorList'
import { timeAgo } from '@/utils/timeAgo'
import { parseScore } from '@/utils/parseScore'
import EmptyState from '@/components/EmptyState.vue'

// 契约 3.10.1:零身份字段(只给 anonymousIdentityId + 昵称),误判标记可取消(3.10.2)
const minScore = ref('')
const maxScore = ref('')
const onlyFalsePositive = ref(false)
const router = useRouter()

/**
 * 跳到「内容处置」窗口并带上帖子号。
 *
 * ⭐ 内容处置不再是独立菜单页：这里用 query 参数触发 AdminLayout 的全局弹窗，
 * 由布局在打开后清掉参数（刷新不会反复弹窗）。
 */
function goDispose(postId) {
  router.push({ path: '/admin/audit', query: { dispose: String(postId) } })
}

const feed = useCursorList(
  ({ cursor, size }) =>
    getAiLabels({
      // 阶段六 minor ⑦:非法输入映射为 undefined(不过滤),NaN 永不上行
      minScore: parseScore(minScore.value) ?? undefined,
      maxScore: parseScore(maxScore.value) ?? undefined,
      falsePositive: onlyFalsePositive.value ? true : undefined,
      cursor,
      size,
    }),
  { size: 20 },
)

async function reload() {
  const min = parseScore(minScore.value)
  const max = parseScore(maxScore.value)
  if (min === null || max === null) {
    ElMessage.warning('分数需为 0-1 之间的数字')
    return
  }
  if (min != null && max != null && min > max) {
    ElMessage.warning('最低分不能大于最高分')
    return
  }
  await feed.reset()
}

async function toggleFalsePositive(l, v) {
  try {
    await markAiFalsePositive(l.labelId, v)
    l.isFalsePositive = v
    ElMessage.success(v ? '已标记为误判' : '已取消误判标记')
  } catch {
    // request 层已 toast;开关视觉回滚(未改 l.isFalsePositive)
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
.toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}

.list {
  min-height: 160px;
}

.label-card {
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 14px 16px;
  margin-bottom: 12px;
}

.label-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.label-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--text-2);
}

.label-sub {
  color: var(--text-3);
  font-size: 12px;
}

.label-time {
  margin-left: auto;
  color: var(--text-3);
  font-size: 12px;
}

.label-preview {
  margin: 10px 0 6px;
  font-size: 14px;
  color: var(--text-1);
  word-break: break-word;
}

.label-foot {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.label-tag {
  font-size: 12px;
  color: var(--text-2);
  background: var(--tag-bg);
  border-radius: 999px;
  padding: 2px 10px;
}

.fp-switch {
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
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
