<template>
  <article class="post-card" @click="$emit('click', post)">
    <div class="post-head">
      <AnonymousBadge :name="post.displayName" />
      <el-tag v-if="post.emotionTag && post.emotionTag !== 'none'" size="small" round class="emotion-tag">
        {{ emotionLabel }}
      </el-tag>
    </div>
    <p class="post-content">{{ post.content }}</p>
    <div v-if="post.images && post.images.length" class="post-images">
      <div v-for="(img, i) in post.images" :key="i" class="post-image">{{ i + 1 }}</div>
    </div>
    <div class="post-foot">
      <span>👍 {{ post.likeCount ?? 0 }}</span>
      <span>💬 {{ post.commentCount ?? 0 }}</span>
      <span class="post-ttl">{{ post.ttlText || '' }}</span>
    </div>
  </article>
</template>

<script setup>
import { computed } from 'vue'
import AnonymousBadge from '@/components/AnonymousBadge.vue'
import { emotionTags, labelOf } from '@/stores/dict'

const props = defineProps({
  post: { type: Object, required: true },
})

defineEmits(['click'])

const emotionLabel = computed(() => labelOf(emotionTags, props.post.emotionTag))
</script>

<style scoped>
.post-card {
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 16px;
  margin-bottom: 14px;
  cursor: pointer;
  transition: transform 0.2s ease, border-color 0.2s ease;
}

.post-card:hover {
  transform: translateY(-2px);
  border-color: var(--border-strong);
}

.post-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.post-content {
  margin: 12px 0;
  font-size: 15px;
  line-height: 1.7;
  color: var(--text-1);
  white-space: pre-wrap;
  word-break: break-word;
}

.post-images {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}

.post-image {
  aspect-ratio: 1;
  background: var(--tag-bg);
  border-radius: var(--radius-md);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--text-3);
}

.post-foot {
  display: flex;
  gap: 16px;
  margin-top: 12px;
  color: var(--text-2);
  font-size: 13px;
}

.post-ttl {
  margin-left: auto;
  color: var(--text-3);
}

.emotion-tag {
  --el-tag-bg-color: var(--tag-bg);
  --el-tag-border-color: transparent;
  --el-tag-text-color: var(--accent);
  border-radius: 999px;
}
</style>
