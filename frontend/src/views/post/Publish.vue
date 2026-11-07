<template>
  <div class="content">
    <h3 class="page-title">发布树洞</h3>

    <section class="publish-section">
      <h4>你的匿名身份</h4>
      <AnonymousBadge v-model="identity" show-refresh />
    </section>

    <section class="publish-section">
      <h4>正文</h4>
      <el-input
        v-model="content"
        type="textarea"
        :rows="6"
        maxlength="2000"
        show-word-limit
        placeholder="说点什么吧……(1-2000 字)"
        @blur="validate"
      />
      <p v-if="contentError" class="error-hint">{{ contentError }}</p>
    </section>

    <section class="publish-section">
      <h4>图片</h4>
      <ImageUpload v-model="images" />
    </section>

    <section class="publish-section">
      <h4>定时销毁</h4>
      <p class="section-hint">1 小时 / 6 小时 / 24 小时 / 7 天 / 永久 —— TTL 选择器与 ≤24h 二次确认阶段三接入</p>
    </section>

    <section class="publish-section">
      <h4>情绪标签</h4>
      <p class="section-hint">10 类情绪标签选择器阶段三接入</p>
    </section>

    <el-button class="publish-btn tap-target" type="primary" disabled>发布（阶段三接入）</el-button>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import AnonymousBadge from '@/components/AnonymousBadge.vue'
import ImageUpload from '@/components/ImageUpload.vue'

// 骨架期：结构与校验就绪，提交接口阶段三接入（文档阶段二任务 8「先搭结构与校验」）
const content = ref('')
const contentError = ref('')
const identity = ref(null)
const images = ref([])

function validate() {
  const text = content.value.trim()
  if (!text) {
    contentError.value = '说点什么吧（1-2000 字）'
    return false
  }
  if (text.length > 2000) {
    contentError.value = '内容不能超过 2000 字'
    return false
  }
  contentError.value = ''
  return true
}
</script>

<style scoped>
.publish-section {
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 16px;
  margin-bottom: 14px;
}

.publish-section h4 {
  margin: 0 0 12px;
  font-size: 15px;
  color: var(--text-1);
}

.section-hint {
  color: var(--text-3);
  font-size: 12px;
  margin: 8px 0 0;
}

.error-hint {
  color: var(--danger, #f56c6c);
  font-size: 12px;
  margin: 6px 0 0;
}

.publish-btn {
  width: 100%;
  margin-top: 4px;
}
</style>
