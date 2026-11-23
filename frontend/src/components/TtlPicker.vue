<template>
  <div class="ttl-picker">
    <div class="ttl-options">
      <button
        v-for="opt in options"
        :key="opt.value"
        type="button"
        class="ttl-option tap-target"
        :class="{ active: modelValue === opt.value }"
        @click="choose(opt)"
      >
        {{ opt.label }}
      </button>
    </div>
    <p class="ttl-hint">到期后内容将自动销毁，不可恢复</p>
  </div>
</template>

<script setup>
import { computed, onMounted } from 'vue'
import { ElMessageBox } from 'element-plus'
import { TTL_OPTIONS, ttlLabelOf, ttlNeedsConfirm } from '@/utils/ttlOptions'
import { useConfigStore } from '@/stores/config'

const props = defineProps({
  modelValue: { type: Number, default: null },
})
const emit = defineEmits(['update:modelValue'])

const configStore = useConfigStore()

// ⭐ 档位来自公开配置（管理员在参数中心维护）；拿不到时回退到内置档位
const options = computed(() => {
  const values = configStore.ttlOptions?.length
    ? configStore.ttlOptions
    : TTL_OPTIONS.map((o) => o.value)
  return values.map((value) => ({ value, label: ttlLabelOf(value) }))
})

onMounted(() => configStore.load())

async function choose(opt) {
  if (ttlNeedsConfirm(opt.value)) {
    // BR-013：≤24h 二次确认，防误选
    try {
      await ElMessageBox.confirm(`内容将在「${opt.label}」后自动销毁，确定吗？`, '定时销毁确认', {
        confirmButtonText: '确定',
        cancelButtonText: '再想想',
        type: 'warning',
      })
    } catch {
      return
    }
  }
  emit('update:modelValue', opt.value)
}
</script>

<style scoped>
.ttl-options {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.ttl-option {
  padding: 8px 16px;
  border-radius: 999px;
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--text-2);
  font-size: 13px;
  cursor: pointer;
  transition: border-color 0.2s ease, color 0.2s ease;
}

.ttl-option:hover {
  color: var(--accent);
  border-color: var(--border-strong);
}

.ttl-option.active {
  border-color: var(--accent);
  color: var(--accent);
  background: color-mix(in srgb, var(--accent) 10%, transparent);
  font-weight: 600;
}

.ttl-hint {
  margin: 8px 0 0;
  color: var(--text-3);
  font-size: 12px;
}
</style>
