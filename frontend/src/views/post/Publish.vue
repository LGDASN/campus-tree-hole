<template>
  <div class="content">
    <h3>发布树洞</h3>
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
  background: #fff;
  border-radius: 12px;
  padding: 14px 16px;
  margin-bottom: 12px;
}

.section-hint {
  color: #c0c4cc;
  font-size: 12px;
  margin: 8px 0 0;
}
</style>
