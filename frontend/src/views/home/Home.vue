<template>
  <div class="content">
    <el-input v-model="keyword" placeholder="搜索树洞（阶段三接入搜索接口）" clearable class="search-input" />
    <div class="tag-row">
      <el-tag
        v-for="tag in emotionTags.filter((t) => t.value !== 'none')"
        :key="tag.value"
        :effect="activeTag === tag.value ? 'dark' : 'plain'"
        round
        class="tap-target tag-item"
        @click="activeTag = activeTag === tag.value ? '' : tag.value"
      >
        {{ tag.label }}
      </el-tag>
    </div>
    <PostCard v-for="post in demoPosts" :key="post.id" :post="post" />
    <p class="feed-hint">以上为静态演示数据，阶段三接入 GET /posts 游标分页与上滑加载</p>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import PostCard from '@/components/PostCard.vue'
import { emotionTags } from '@/stores/dict'

const keyword = ref('')
const activeTag = ref('')

const demoPosts = [
  {
    id: 1,
    displayName: '今晚的橘猫',
    emotionTag: 'anxious',
    content: '马上要考试了，复习不完了怎么办……',
    images: [],
    likeCount: 12,
    commentCount: 3,
    ttlText: '6 小时后销毁',
  },
  {
    id: 2,
    displayName: '热心的玻璃杯',
    emotionTag: 'happy',
    content: '今天食堂的糖醋排骨居然没被抢完，开心！',
    images: [],
    likeCount: 5,
    commentCount: 0,
    ttlText: '1 小时后销毁',
  },
  {
    id: 3,
    displayName: '安静的实验报告',
    emotionTag: 'help',
    content: '有没有人知道图书馆几点闭馆？',
    images: [],
    likeCount: 1,
    commentCount: 2,
    ttlText: '永久保留',
  },
]
</script>

<style scoped>
.search-input {
  margin-bottom: 10px;
}

.tag-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 14px;
}

.tag-item {
  cursor: pointer;
}

.feed-hint {
  text-align: center;
  color: #c0c4cc;
  font-size: 12px;
  margin-top: 20px;
}
</style>
