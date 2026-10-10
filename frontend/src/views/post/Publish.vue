<template>
  <div class="content">
    <h3 class="page-title">发布树洞</h3>
    <section class="publish-section">
      <h4>你的匿名身份</h4>
      <AnonymousBadge name="今晚的橘猫" show-refresh />
      <p class="section-hint">「换一个」与真实身份预览阶段二接入（GET /anonymous/identity）</p>
    </section>
    <section class="publish-section">
      <h4>图片</h4>
      <ImageUpload />
    </section>
    <section class="publish-section">
      <h4>定时销毁</h4>
      <p class="section-hint">TTL 选择器（1h/6h/24h/7d/永久 + 二次确认）阶段三接入</p>
    </section>
  </div>
</template>

<script setup>
import AnonymousBadge from '@/components/AnonymousBadge.vue'
import ImageUpload from '@/components/ImageUpload.vue'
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
</style>
