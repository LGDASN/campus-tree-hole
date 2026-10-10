<template>
  <article class="post-card" @click="$emit('click', post)">
    <div class="post-head">
      <AnonymousBadge :name="post.displayName" />
      <el-tag v-if="post.emotionTag && post.emotionTag !== 'none'" size="small" round>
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
  background: #fff;
  border-radius: 12px;
  padding: 14px 16px;
  margin-bottom: 12px;
  cursor: pointer;
}

.post-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.post-content {
  margin: 10px 0;
  font-size: 15px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
}

.post-images {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
}

.post-image {
  aspect-ratio: 1;
  background: #f0f1f3;
  border-radius: 6px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #c0c4cc;
}

.post-foot {
  display: flex;
  gap: 16px;
  margin-top: 10px;
  color: #909399;
  font-size: 13px;
}

.post-ttl {
  margin-left: auto;
  color: #c0c4cc;
}
</style>
