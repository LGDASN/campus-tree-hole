<template>
  <div class="content">
    <h3 class="page-title">树洞详情</h3>

    <!-- 已销毁(契约 3.4.5:20002,友好提示而非报错) -->
    <div v-if="destroyed" class="detail-card destroyed-card">
      <EmptyState title="内容已销毁" description="这条树洞到了设定的时间，已经自动销毁啦" />
      <el-button class="tap-target" type="primary" @click="router.push('/home')">回到首页</el-button>
    </div>

    <div v-else-if="loadFailed" class="detail-card">
      <div class="load-failed">
        <p class="failed-text">加载失败，请检查网络后重试</p>
        <el-button class="tap-target" type="primary" @click="load">重试</el-button>
      </div>
    </div>

    <div v-else v-loading="loading" class="detail-card">
      <template v-if="post">
        <div class="detail-head">
          <span class="detail-avatar" :style="{ background: avatarColor(post.avatarSeed || post.displayName) }">
            {{ (post.displayName || '匿')[0] }}
          </span>
          <span class="detail-name">{{ post.displayName }}</span>
          <el-tag v-if="post.isAuthor" size="small" class="author-tag">楼主</el-tag>
          <el-tag v-if="emotionLabel" size="small" round class="emotion-tag">{{ emotionLabel }}</el-tag>
          <span v-if="post.ipRegion" class="detail-region">{{ post.ipRegion }}</span>
          <span class="detail-time">{{ timeAgo(post.createdAt) }} · {{ ttlLabel(post.destroyAt) }}</span>
        </div>

        <div v-if="post.status === 'blocked'" class="blocked-hint">
          该内容因违规已被限制展示（仅自己可见）
        </div>

        <p class="detail-content">{{ post.content }}</p>

        <div v-if="post.images && post.images.length" class="detail-images">
          <img
            v-for="(img, i) in post.images"
            :key="i"
            :src="assetUrl(img)"
            class="detail-image"
            :alt="`图片 ${i + 1}`"
            @click="openImage(img)"
          />
        </div>

        <div class="detail-actions">
          <button
            class="action-btn tap-target"
            :class="{ active: post.liked }"
            type="button"
            :disabled="acting"
            @click="toggle('like')"
          >
            👍 {{ post.likeCount }}
          </button>
          <button
            class="action-btn tap-target"
            :class="{ active: post.favorited }"
            type="button"
            :disabled="acting"
            @click="toggle('favorite')"
          >
            ⭐ {{ post.favoriteCount }}
          </button>
          <button class="action-btn tap-target" type="button" @click="reportVisible = true">
            🚩 举报
          </button>
        </div>

        <!-- AI 回复(契约 3.4.5 内嵌)。FR-AI-005:必须渲染 aiDisclosureText,这是法定义务 -->
        <div v-if="post.aiReply" class="ai-reply">
          <p class="ai-content">{{ post.aiReply.content }}</p>
          <span class="ai-badge">{{ post.aiReply.aiDisclosureText || '本回复由 AI 生成' }}</span>
        </div>

        <CommentList :post-id="post.postId" />

        <!-- 举报(契约 3.6.2):高危理由视觉提示、self_harm 危机干预 -->
        <ReportDialog v-model="reportVisible" target-type="post" :target-id="post.postId" />
      </template>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getPostDetail, toggleFavorite, toggleLike } from '@/api/post'
import { useUserStore } from '@/stores/user'
import { avatarColor } from '@/utils/avatar'
import { timeAgo, ttlLabel } from '@/utils/timeAgo'
import { assetUrl } from '@/utils/assetUrl'
import { emotionTags, labelOf } from '@/stores/dict'
import CommentList from '@/components/CommentList.vue'
import EmptyState from '@/components/EmptyState.vue'
import ReportDialog from '@/components/ReportDialog.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const post = ref(null)
const loading = ref(true)
const destroyed = ref(false)
const loadFailed = ref(false)
const acting = ref(false)
const reportVisible = ref(false)

const emotionLabel = computed(() => {
  if (!post.value) return ''
  const label = labelOf(emotionTags, post.value.emotionTag)
  return post.value.emotionTag !== 'none' ? label : ''
})

async function load() {
  loading.value = true
  loadFailed.value = false
  destroyed.value = false
  try {
    post.value = await getPostDetail(route.params.id)
  } catch (e) {
    // 20002(已销毁)/10004(不存在)等由 request 层 toast;这里按销毁/失败区分展示
    destroyed.value = /已销毁/.test(e?.message || '')
    loadFailed.value = !destroyed.value
  } finally {
    loading.value = false
  }
}

function openImage(img) {
  window.open(assetUrl(img), '_blank')
}

async function toggle(action) {
  if (!userStore.isLoggedIn) {
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  if (!post.value || acting.value) return
  acting.value = true
  try {
    if (action === 'like') {
      const res = await toggleLike(post.value.postId, post.value.liked) // cancel = 当前已赞
      post.value.liked = res.liked
      post.value.likeCount = res.likeCount
    } else {
      const res = await toggleFavorite(post.value.postId, post.value.favorited)
      post.value.favorited = res.favorited
      post.value.favoriteCount = res.favoriteCount
    }
  } finally {
    acting.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.detail-card {
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 20px;
  margin-top: 12px;
  min-height: 200px;
}

.destroyed-card {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
}

.detail-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.detail-avatar {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-size: 15px;
  flex-shrink: 0;
}

.detail-name {
  color: var(--text-1);
  font-size: 15px;
  font-weight: 600;
}

.author-tag {
  --el-tag-bg-color: color-mix(in srgb, var(--accent) 15%, transparent);
  --el-tag-border-color: transparent;
  --el-tag-text-color: var(--accent);
  border-radius: 999px;
  height: 20px;
  font-size: 11px;
}

.emotion-tag {
  --el-tag-bg-color: var(--tag-bg);
  --el-tag-border-color: transparent;
  --el-tag-text-color: var(--accent);
  border-radius: 999px;
}

.detail-region {
  color: var(--text-3);
  font-size: 12px;
}

.detail-time {
  margin-left: auto;
  color: var(--text-3);
  font-size: 12px;
}

.blocked-hint {
  margin-top: 12px;
  padding: 10px 14px;
  border-radius: var(--radius-md);
  background: color-mix(in srgb, var(--accent) 10%, transparent);
  border: 1px solid color-mix(in srgb, var(--accent) 30%, transparent);
  color: var(--text-1);
  font-size: 13px;
}

.detail-content {
  margin: 14px 0;
  font-size: 15px;
  line-height: 1.8;
  color: var(--text-1);
  white-space: pre-wrap;
  word-break: break-word;
}

.detail-images {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  margin-bottom: 14px;
}

.detail-image {
  width: 100%;
  aspect-ratio: 1;
  object-fit: cover;
  border-radius: var(--radius-md);
  cursor: pointer;
}

.detail-actions {
  display: flex;
  gap: 10px;
  padding: 12px 0;
  border-top: 1px solid var(--border);
  border-bottom: 1px solid var(--border);
  margin-bottom: 16px;
}

.action-btn {
  border: 1px solid var(--border);
  border-radius: 999px;
  background: var(--surface);
  color: var(--text-2);
  font-size: 13px;
  padding: 7px 16px;
  cursor: pointer;
  transition: border-color 0.2s ease, color 0.2s ease;
}

.action-btn:hover {
  border-color: var(--border-strong);
  color: var(--text-1);
}

.action-btn.active {
  border-color: var(--accent);
  color: var(--accent);
}

.action-btn:disabled {
  cursor: not-allowed;
  opacity: 0.7;
}

.ai-reply {
  margin-bottom: 16px;
  padding: 12px 14px;
  border-radius: var(--radius-md);
  background: var(--tag-bg);
  border: 1px dashed var(--border-strong);
}

.ai-content {
  margin: 0;
  font-size: 14px;
  line-height: 1.7;
  color: var(--text-1);
}

.ai-badge {
  display: inline-block;
  margin-top: 8px;
  font-size: 11px;
  color: var(--text-3);
  border: 1px solid var(--border-strong);
  border-radius: 999px;
  padding: 2px 10px;
}

.load-failed {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  padding-top: 40px;
}

.failed-text {
  color: var(--text-3);
  font-size: 13px;
}
</style>
