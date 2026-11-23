<template>
  <div class="admin-stepper" :class="{ 'is-disabled': disabled }">
    <button
      type="button"
      class="stepper-btn"
      :disabled="disabled || isMin"
      aria-label="减少"
      @click="step(-1)"
    >
      <span class="stepper-sign">−</span>
    </button>
    <input
      ref="inputRef"
      class="stepper-input"
      type="text"
      inputmode="numeric"
      autocomplete="off"
      aria-label="天数"
      :value="modelValue"
      :disabled="disabled"
      @input="onInput"
      @blur="normalize"
      @keydown.up.prevent="step(1)"
      @keydown.down.prevent="step(-1)"
    />
    <button
      type="button"
      class="stepper-btn"
      :disabled="disabled || isMax"
      aria-label="增加"
      @click="step(1)"
    >
      <span class="stepper-sign">+</span>
    </button>
  </div>
</template>

<script setup>
import { computed } from 'vue'

/**
 * 管理端「天数」增减控件。
 *
 * 为什么不用 el-input-number：EP 的默认尺寸与两侧按钮在小弹窗里偏重，
 * 而处置用户弹窗的视觉要求是「精致、克制」。这里用原生 input + 两个细按钮，
 * 保持一个 34px 高的整体控件，同时保留键盘上下键与最小/最大边界。
 */
const props = defineProps({
  modelValue: { type: Number, default: 0 },
  min: { type: Number, default: 0 },
  max: { type: Number, default: 365 },
  disabled: { type: Boolean, default: false },
})

const emit = defineEmits(['update:modelValue'])

const isMin = computed(() => props.modelValue != null && props.modelValue <= props.min)
const isMax = computed(() => props.modelValue != null && props.modelValue >= props.max)

function clamp(value) {
  if (!Number.isFinite(value)) return props.min
  return Math.min(props.max, Math.max(props.min, Math.round(value)))
}

function step(delta) {
  if (props.disabled) return
  emit('update:modelValue', clamp((props.modelValue ?? props.min) + delta))
}

function onInput(event) {
  const raw = event.target.value.replace(/[^\d]/g, '')
  if (raw === '') {
    // 允许中途清空（否则用户无法把 7 改成 30），由 blur 兜底恢复最小值
    emit('update:modelValue', null)
    return
  }
  emit('update:modelValue', clamp(Number(raw)))
}

function normalize() {
  if (props.modelValue == null || !Number.isFinite(props.modelValue)) {
    emit('update:modelValue', props.min)
  }
}
</script>

<style scoped>
.admin-stepper {
  display: inline-flex;
  align-items: stretch;
  height: 34px;
  border: 1px solid #e5e9f0;
  border-radius: 8px;
  background: #fff;
  overflow: hidden;
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.admin-stepper:focus-within {
  border-color: #b9c7ea;
  box-shadow: 0 0 0 3px rgba(78, 116, 217, 0.12);
}

.stepper-btn {
  width: 34px;
  border: 0;
  background: #fafbfc;
  color: #8b95a6;
  font-size: 15px;
  line-height: 1;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.stepper-btn:hover:not(:disabled) {
  background: #eef3fc;
  color: #4e74d9;
}

.stepper-btn:disabled {
  color: #ccd2dc;
  cursor: not-allowed;
}

.stepper-sign {
  display: inline-block;
  transform: translateY(-1px);
}

.stepper-input {
  width: 58px;
  border: 0;
  border-left: 1px solid #f0f2f6;
  border-right: 1px solid #f0f2f6;
  background: #fff;
  color: #1f2733;
  font-size: 14px;
  font-variant-numeric: tabular-nums;
  text-align: center;
  outline: none;
}

.stepper-input:disabled {
  background: #fafbfc;
  color: #98a2b3;
}

.is-disabled {
  opacity: 0.7;
}
</style>
