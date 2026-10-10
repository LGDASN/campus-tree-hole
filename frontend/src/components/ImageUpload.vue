<template>
  <div class="image-upload">
    <div v-for="(img, i) in modelValue" :key="i" class="upload-item">{{ i + 1 }}</div>
    <div v-if="modelValue.length < 9" class="upload-item upload-add">+</div>
    <p class="upload-hint">最多 9 张，单张不超过 10MB（上传功能阶段二接入，含大小/类型预校验）</p>
  </div>
</template>

<script setup>
defineProps({
  modelValue: { type: Array, default: () => [] },
})
</script>

<style scoped>
.image-upload {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.upload-item {
  width: 88px;
  height: 88px;
  border-radius: 8px;
  background: #f0f1f3;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #c0c4cc;
}

.upload-add {
  font-size: 24px;
  border: 1px dashed #dcdfe6;
  background: #fff;
}

.upload-hint {
  flex-basis: 100%;
  margin: 4px 0 0;
  color: #c0c4cc;
  font-size: 12px;
}
</style>
