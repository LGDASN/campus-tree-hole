<template>
  <div class="empty-state">
    <el-empty :description="description" />
    <p v-if="title" class="empty-title">{{ title }}</p>
    <el-button v-if="actionText" class="tap-target" size="small" @click="$emit('action')">
      {{ actionText }}
    </el-button>
  </div>
</template>

<script setup>
defineProps({
  title: { type: String, default: '' },
  description: { type: String, default: '这里还空空的' },
  actionText: { type: String, default: '' },
})

defineEmits(['action'])
</script>

<style scoped>
.empty-state {
  padding: 32px 0;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.empty-state :deep(.el-empty__description p) {
  color: var(--text-3);
}

.empty-title {
  margin: 8px 0 12px;
  font-size: 15px;
  color: var(--text-1);
}
</style>
