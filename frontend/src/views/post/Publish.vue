<template>
  <div class="content">
    <h3 class="page-title">发布树洞</h3>

    <section class="publish-section">
      <h4>你的匿名身份</h4>
      <AnonymousBadge v-model="identity" show-refresh />
    </section>

    <section class="publish-section">
      <h4>标题</h4>
      <el-input
        v-model="title"
        maxlength="60"
        show-word-limit
        placeholder="一句话说清这条树洞在讲什么（1-60 字）"
        @blur="validate"
      />
      <p v-if="titleError" class="error-hint">{{ titleError }}</p>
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
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { createPost } from '@/api/post'
import { DEFAULT_TTL } from '@/utils/ttlOptions'
import { useConfigStore } from '@/stores/config'
import AnonymousBadge from '@/components/AnonymousBadge.vue'
import ImageUpload from '@/components/ImageUpload.vue'
import TtlPicker from '@/components/TtlPicker.vue'
import EmotionTagPicker from '@/components/EmotionTagPicker.vue'

const router = useRouter()
const configStore = useConfigStore()

const content = ref('')
const contentError = ref('')
// ⭐ 标题：前端强制填写（1-60 字）。后端允许不传（由正文派生），
//    但那只是给老客户端/第三方调用的兼容，不该成为用户路径上的"帮用户想标题"。
const title = ref('')
const titleError = ref('')
const identity = ref(null)
const images = ref([])
const ttl = ref(DEFAULT_TTL)
const emotionTag = ref('none')
const submitting = ref(false)

// ⭐ 默认 TTL 也来自参数中心（管理员可改），而不是写死 24 小时；拿不到时回退 DEFAULT_TTL
onMounted(async () => {
  await configStore.load()
  if (configStore.defaultTtl != null) {
    ttl.value = configStore.defaultTtl
  }
})

function validate() {
  const t = title.value.trim()
  if (!t) {
    titleError.value = '起个标题吧（1-60 字）'
  } else if (t.length > 60) {
    titleError.value = '标题不能超过 60 字'
  } else {
    titleError.value = ''
  }

  const text = content.value.trim()
  if (!text) {
    contentError.value = '说点什么吧（1-2000 字）'
  } else if (text.length > 2000) {
    contentError.value = '内容不能超过 2000 字'
  } else {
    contentError.value = ''
  }
  return !titleError.value && !contentError.value
}

async function submit() {
  if (!validate()) return
  submitting.value = true
  try {
    // 契约 3.4.1：回传预览身份避免服务端重复生成；images 传 url 数组；ttl 用秒
    const data = await createPost({
      title: title.value.trim(),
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
