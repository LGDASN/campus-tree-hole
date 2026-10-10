<template>
  <div class="anonymous-badge">
    <span class="anon-avatar">{{ initial }}</span>
    <span class="anon-name">{{ name }}</span>
    <el-button
      v-if="showRefresh"
      class="tap-target"
      text
      circle
      size="small"
      title="换一个"
      @click="$emit('regenerate')"
    >
      <el-icon><Refresh /></el-icon>
    </el-button>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { Refresh } from '@element-plus/icons-vue'

const props = defineProps({
  name: { type: String, required: true },
  showRefresh: { type: Boolean, default: false },
})

defineEmits(['regenerate'])

const initial = computed(() => (props.name || '匿').slice(0, 1))
</script>

<style scoped>
.anonymous-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.anon-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border-radius: 50%;
  background: var(--gradient);
  color: var(--accent-contrast);
  font-size: 13px;
  box-shadow: 0 2px 8px var(--bg-glow-a);
}

.anon-name {
  color: var(--text-2);
  font-size: 13px;
}
</style>
