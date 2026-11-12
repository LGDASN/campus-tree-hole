<template>
  <div class="emotion-picker">
    <button
      v-for="tag in emotionTags"
      :key="tag.value"
      type="button"
      class="emotion-option tap-target"
      :class="{ active: modelValue === tag.value }"
      @click="emit('update:modelValue', tag.value)"
    >
      {{ tag.label }}
    </button>
  </div>
</template>

<script setup>
import { emotionTags } from '@/stores/dict'

defineProps({
  modelValue: { type: String, default: 'none' },
})
const emit = defineEmits(['update:modelValue'])
</script>

<style scoped>
.emotion-picker {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.emotion-option {
  padding: 8px 14px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--text-2);
  font-size: 13px;
  cursor: pointer;
  transition: border-color 0.2s ease, color 0.2s ease;
}

.emotion-option:hover {
  color: var(--accent);
  border-color: var(--border-strong);
}

.emotion-option.active {
  border-color: var(--accent);
  color: var(--accent);
  background: color-mix(in srgb, var(--accent) 10%, transparent);
  font-weight: 600;
}
</style>
