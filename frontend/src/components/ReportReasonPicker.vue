<template>
  <div class="reason-picker">
    <button
      v-for="r in reasons"
      :key="r.code"
      type="button"
      class="reason-option tap-target"
      :class="{ active: modelValue === r.code, urgent: priorityMeta(r.priority).type === 'danger' }"
      @click="emit('update:modelValue', r.code)"
    >
      {{ r.name }}
    </button>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { getReportReasons } from '@/api/report'
import { priorityMeta } from '@/utils/auditUtils'

// 契约 3.6.1:理由与优先级来自后端,不在前端写死;高危理由(urgent)红色视觉提示
defineProps({
  modelValue: { type: String, default: '' },
})
const emit = defineEmits(['update:modelValue'])

const reasons = ref([])
onMounted(async () => {
  reasons.value = await getReportReasons()
})
</script>

<style scoped>
.reason-picker {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.reason-option {
  padding: 8px 14px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--text-2);
  font-size: 13px;
  cursor: pointer;
  transition: border-color 0.2s ease, color 0.2s ease;
}

.reason-option:hover {
  color: var(--accent);
  border-color: var(--border-strong);
}

.reason-option.active {
  border-color: var(--accent);
  color: var(--accent);
  background: color-mix(in srgb, var(--accent) 10%, transparent);
  font-weight: 600;
}

.reason-option.urgent {
  color: var(--danger, #f56c6c);
  border-color: color-mix(in srgb, var(--danger, #f56c6c) 40%, transparent);
}

.reason-option.urgent.active {
  background: color-mix(in srgb, var(--danger, #f56c6c) 10%, transparent);
  font-weight: 600;
}
</style>
