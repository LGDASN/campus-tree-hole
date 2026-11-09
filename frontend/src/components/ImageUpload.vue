<template>
  <div class="image-upload">
    <div v-for="(img, i) in modelValue" :key="img.url" class="upload-item uploaded">
      <img :src="assetUrl(img.thumbUrl || img.url)" :alt="'图片 ' + (i + 1)" />
      <button class="remove-btn tap-target" type="button" title="移除" @click="removeAt(i)">×</button>
    </div>
    <el-upload
      v-if="modelValue.length < max"
      class="upload-add-wrap"
      :show-file-list="false"
      :auto-upload="false"
      accept=".jpg,.jpeg,.png,.gif"
      :on-change="handleChange"
      :disabled="uploading"
    >
      <div class="upload-item upload-add">{{ uploading ? '上传中…' : '+' }}</div>
    </el-upload>
    <p class="upload-hint">最多 {{ max }} 张，单张不超过 10MB，仅支持 JPEG / PNG / GIF；上传后将自动移除照片位置信息</p>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { uploadImage } from '@/api/upload'
import { validateImageFile } from '@/utils/imageRules'
import { assetUrl } from '@/utils/assetUrl'

const props = defineProps({
  modelValue: { type: Array, default: () => [] }, // [{url, thumbUrl, ...}]（接口文档 3.2.1 响应）
  max: { type: Number, default: 9 }, // 证据上传等场景限 3 张（契约 3.6.2 evidenceUrls ≤3）
})
const emit = defineEmits(['update:modelValue'])

const uploading = ref(false)

async function handleChange(file) {
  const check = validateImageFile(file.raw)
  if (!check.valid) {
    ElMessage.warning(check.message)
    return
  }
  if (props.modelValue.length >= props.max) {
    ElMessage.warning(`最多上传 ${props.max} 张图片`)
    return
  }
  uploading.value = true
  try {
    const result = await uploadImage(file.raw) // 失败时 request 层已 toast 后端 message
    emit('update:modelValue', [...props.modelValue, result])
    ElMessage.success('上传成功，已移除照片位置信息')
  } finally {
    uploading.value = false
  }
}

function removeAt(index) {
  emit('update:modelValue', props.modelValue.filter((_, i) => i !== index))
}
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
  border-radius: var(--radius-md);
  background: var(--tag-bg);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--text-3);
}

.uploaded {
  position: relative;
  overflow: hidden;
}

.uploaded img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.remove-btn {
  position: absolute;
  top: 4px;
  right: 4px;
  width: 22px;
  height: 22px;
  border: none;
  border-radius: 50%;
  background: rgba(0, 0, 0, 0.55);
  color: #fff;
  font-size: 14px;
  line-height: 1;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
}

.upload-add {
  font-size: 24px;
  border: 1px dashed var(--border-strong);
  background: transparent;
  color: var(--text-2);
  transition: border-color 0.2s ease, color 0.2s ease;
}

.upload-add:hover {
  border-color: var(--accent);
  color: var(--accent);
}

.upload-hint {
  flex-basis: 100%;
  margin: 4px 0 0;
  color: var(--text-3);
  font-size: 12px;
}
</style>
