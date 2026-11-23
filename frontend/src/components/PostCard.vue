<template>
  <router-link :to="`/posts/${post.postId}`" class="post-card">
    <div class="card-head">
      <span class="card-avatar" :style="{ background: avatarColor(post.avatarSeed || post.displayName) }">
        {{ (post.displayName || '匿')[0] }}
      </span>
      <span class="card-name">{{ post.displayName }}</span>
      <el-tag v-if="emotionLabel" size="small" round class="emotion-tag">{{ emotionLabel }}</el-tag>
      <span v-if="post.ipRegion" class="card-region">{{ post.ipRegion }}</span>
    </div>

    <!-- ⭐ 状态提示放在卡片内部（而不是页面在卡片上方另起一条横条）：
         它描述的是"这一条内容"的状态，属于卡片自身的信息层级。 -->
    <p v-if="post.status === 'blocked'" class="card-flag card-flag-danger">
      该内容因违规已被限制展示（仅自己可见）
    </p>
    <p v-else-if="post.status === 'pending'" class="card-flag card-flag-warn">
      内容正在审核中，通过后自动发布（仅自己可见）
    </p>

    <h3 v-if="post.title" class="post-title">{{ post.title }}</h3>

    <p class="post-content">{{ post.content }}</p>

    <div v-if="(post.images && post.images.length) || post.imageCount" class="post-images">
      <template v-if="post.images && post.images.length">
        <img v-for="(img, i) in post.images.slice(0, 3)" :key="i" :src="assetUrl(img)" class="post-image" :alt="`图片 ${i + 1}`" loading="lazy" />
        <span v-if="post.images.length > 3" class="image-more">{{ post.images.length }} 张</span>
      </template>
      <span v-else class="post-image placeholder">🖼 {{ post.imageCount }} 张图片</span>
    </div>

    <div class="post-foot">
      <span>👍 {{ post.likeCount ?? 0 }}</span>
      <span>💬 {{ post.commentCount ?? 0 }}</span>
      <span>⭐ {{ post.favoriteCount ?? 0 }}</span>
      <span class="foot-time">{{ timeAgo(post.createdAt) }}</span>
      <span class="foot-ttl">{{ ttlLabel(post.destroyAt) }}</span>
    </div>
  </router-link>
</template>

<script setup>
import { computed } from 'vue'
import { avatarColor } from '@/utils/avatar'
import { timeAgo, ttlLabel } from '@/utils/timeAgo'
import { assetUrl } from '@/utils/assetUrl'
import { emotionTags, labelOf } from '@/stores/dict'

// 契约 3.4.4 帖子卡片字段;3.1.6「我的树洞」无 images 数组但有 imageCount;3.1.8 收藏列表字段与 3.4.4 一致
const props = defineProps({
  post: { type: Object, required: true },
})

const emotionLabel = computed(() => {
  const tag = labelOf(emotionTags, props.post.emotionTag)
  return props.post.emotionTag !== 'none' ? tag : ''
})
</script>

<style scoped>
.post-card {
  display: block;
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 16px;
  margin-bottom: 14px;
  transition: transform 0.2s ease, border-color 0.2s ease;
  text-decoration: none;
}

.post-card:hover {
  transform: translateY(-2px);
  border-color: var(--border-strong);
}

.card-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.card-avatar {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-size: 13px;
  flex-shrink: 0;
}

.card-name {
  color: var(--text-2);
  font-size: 13px;
  font-weight: 600;
}

.card-region {
  margin-left: auto;
  color: var(--text-3);
  font-size: 12px;
}

/* ⭐ 卡片内状态提示：不抢内容，但让人一眼知道"这条为什么受限" */
.card-flag {
  margin: 10px 0 0;
  padding: 6px 10px;
  border-radius: 6px;
  font-size: 12px;
  line-height: 1.5;
}

.card-flag-danger {
  background: #fdf0ef;
  color: #c9655f;
}

.card-flag-warn {
  background: #fdf4e7;
  color: #b3771f;
}

.post-title {
  margin: 12px 0 0;
  font-size: 16px;
  font-weight: 600;
  line-height: 1.5;
  color: var(--text-1);
  /* 标题最多两行：列表里它是"要不要点"的判断依据，不是全文 */
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-word;
}

.post-content {
  margin: 8px 0 12px;
  font-size: 14px;
  line-height: 1.7;
  color: var(--text-2);
  /* 列表里的正文只是"预览"：3 行足够，点开看全文 */
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
  white-space: pre-wrap;
  word-break: break-word;
}

.post-images {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  position: relative;
}

.post-image {
  width: 100%;
  aspect-ratio: 1;
  object-fit: cover;
  background: var(--tag-bg);
  border-radius: var(--radius-md);
}

.post-image.placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--text-3);
  font-size: 12px;
}

.image-more {
  position: absolute;
  right: 8px;
  bottom: 8px;
  background: rgba(0, 0, 0, 0.55);
  color: #fff;
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 999px;
}

.post-foot {
  display: flex;
  gap: 16px;
  margin-top: 12px;
  color: var(--text-2);
  font-size: 13px;
}

.foot-time {
  margin-left: auto;
  color: var(--text-3);
}

.foot-ttl {
  color: var(--text-3);
}

.emotion-tag {
  --el-tag-bg-color: var(--tag-bg);
  --el-tag-border-color: transparent;
  --el-tag-text-color: var(--accent);
  border-radius: 999px;
}
</style>
