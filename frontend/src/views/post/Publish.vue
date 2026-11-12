<template>
  <div class="content">
    <h3 class="page-title">发布树洞</h3>

    <section class="publish-section">
      <h4>你的匿名身份</h4>
      <AnonymousBadge v-model="identity" show-refresh />
    </section>

    <section class="publish-section">
      <h4>正文</h4>
      <el-input
        v-model="content"
        type="textarea"
        :rows="6"
        maxlength="2000"
        show-word-limit
        placeholder="说点什么吧……(1-2000 字)"
        @blur="validate"
      />
      <p v-if="contentError" class="error-hint">{{ contentError }}</p>
    </section>

    <section class="publish-section">
      <h4>图片</h4>
      <ImageUpload v-model="images" />
    </section>

    <section class="publish-section">
      <h4>定时销毁</h4>
      <TtlPicker v-model="ttl" />
    </section>

    <section class="publish-section">
      <h4>情绪标签</h4>
      <EmotionTagPicker v-model="emotionTag" />
    </section>

    <el-button class="publish-btn tap-target" type="primary" :loading="submitting" @click="submit">
      发布
    </el-button>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { createPost } from '@/api/post'
import { DEFAULT_TTL } from '@/utils/ttlOptions'
import AnonymousBadge from '@/components/AnonymousBadge.vue'
import ImageUpload from '@/components/ImageUpload.vue'
import TtlPicker from '@/components/TtlPicker.vue'
import EmotionTagPicker from '@/components/EmotionTagPicker.vue'

const router = useRouter()

const content = ref('')
const contentError = ref('')
const identity = ref(null)
const images = ref([])
const ttl = ref(DEFAULT_TTL)
const emotionTag = ref('none')
const submitting = ref(false)

function validate() {
  const text = content.value.trim()
  if (!text) {
    contentError.value = '说点什么吧（1-2000 字）'
    return false
  }
  if (text.length > 2000) {
    contentError.value = '内容不能超过 2000 字'
    return false
  }
  contentError.value = ''
  return true
}

async function submit() {
  if (!validate()) return
  submitting.value = true
  try {
    // 契约 3.4.1：回传预览身份避免服务端重复生成；images 传 url 数组；ttl 用秒
    const data = await createPost({
      content: content.value.trim(),
      images: images.value.map((i) => i.url),
      emotionTag: emotionTag.value,
      ttl: ttl.value,
      anonymousIdentityId: identity.value?.anonymousIdentityId ?? undefined,
    })
    if (data.status === 'pending') {
      // intercept 命中：受理成功、等待审核（不是失败，不能弹错误）
      await ElMessageBox.alert('内容正在审核，通过后自动发布', '已提交', { confirmButtonText: '知道了' })
    } else {
      ElMessage.success('发布成功')
    }
    router.push('/home')
  } finally {
    submitting.value = false
  }
}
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

.error-hint {
  color: var(--danger, #f56c6c);
  font-size: 12px;
  margin: 6px 0 0;
}

.publish-btn {
  width: 100%;
  margin-top: 4px;
}
</style>
