<template>
  <el-dialog
    v-model="visible"
    class="admin-modal content-modal"
    width="680px"
    align-center
    :close-on-click-modal="false"
    @closed="onClosed"
  >
    <template #header>
      <div class="modal-head">
        <h3 class="modal-title">内容处置</h3>
        <p class="modal-sub">输入帖子 ID 即可直接处置，不要求该帖子已有审核任务</p>
      </div>
    </template>

    <div class="modal-body">
      <div class="lookup-row">
        <el-input
          v-model.trim="postIdInput"
          class="lookup-input"
          placeholder="输入帖子 ID"
          clearable
          @keyup.enter="loadPost"
        >
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-button type="primary" :loading="loading" @click="loadPost">查看内容</el-button>
      </div>

      <div v-if="loadFailed" class="lookup-failed">
        <p>未找到该帖子，请确认 ID 是否正确</p>
        <el-button size="small" @click="loadPost">重试</el-button>
      </div>

      <template v-else-if="content">
        <!-- 内容卡：审核视角，只有匿名身份，没有任何真实身份字段 -->
        <section class="content-card">
          <div class="content-head">
            <el-tag :type="statusMeta.type" size="small">{{ statusMeta.label }}</el-tag>
            <span class="content-author">{{ content.displayName || '匿名用户' }}</span>
            <el-tag v-if="emotionLabel" size="small" round class="emotion-tag">{{ emotionLabel }}</el-tag>
            <span class="content-meta">帖子 #{{ content.targetId }}</span>
            <span v-if="content.ipRegion" class="content-meta">{{ content.ipRegion }}</span>
            <span v-if="content.createdAt" class="content-meta">{{ timeAgo(content.createdAt) }}</span>
          </div>
          <p class="content-text">{{ content.content }}</p>
          <div v-if="content.images && content.images.length" class="content-images">
            <img
              v-for="(img, i) in content.images"
              :key="i"
              :src="assetUrl(img)"
              class="content-image"
              :alt="`图片 ${i + 1}`"
            />
          </div>
          <p v-if="content.previousViolations > 0" class="content-violations">
            该作者历史违规 {{ content.previousViolations }} 次（仅次数，不含身份）
          </p>
        </section>

        <section class="dispose-form">
          <div class="field-block">
            <div class="field-head">
              <span class="field-label">处置方式</span>
              <span class="field-hint">限流：内容可发布但不进首页；屏蔽：立即下架</span>
            </div>
            <div class="segmented" role="group" aria-label="处置方式">
              <button
                v-for="opt in RESULT_OPTIONS"
                :key="opt.value"
                type="button"
                class="seg"
                :class="{ 'is-active': form.result === opt.value }"
                :aria-pressed="form.result === opt.value"
                @click="form.result = opt.value"
              >
                {{ opt.label }}
              </button>
            </div>
          </div>

          <div v-if="form.result === 'ban'" class="field-block days-row">
            <div class="field-head">
              <span class="field-label">封号天数</span>
              <span class="field-hint">0 = 永久，只能人工解禁</span>
            </div>
            <AdminNumberStepper v-model="form.banDays" :min="0" :max="365" />
          </div>

          <div class="grid-2">
            <label class="field-block">
              <span class="field-label">处置理由</span>
              <el-select v-model="form.reasonCode" placeholder="选择理由模板" class="field-control">
                <el-option v-for="r in reasons" :key="r.code" :value="r.code" :label="r.name" />
              </el-select>
            </label>
            <label class="field-block">
              <span class="field-label">补充说明</span>
              <el-input
                v-model="form.reasonDetail"
                placeholder="选填，最长 500 字"
                maxlength="500"
                class="field-control"
              />
            </label>
          </div>
        </section>
      </template>

      <div v-else class="lookup-empty">
        <el-icon class="empty-icon"><Document /></el-icon>
        <p class="empty-title">还没有选择内容</p>
        <p class="empty-desc">输入帖子 ID 后点「查看内容」，即可预览并直接处置</p>
      </div>
    </div>

    <template #footer>
      <div class="modal-footer">
        <span class="footer-note">处置结果会通知作者，并记入操作日志</span>
        <div class="footer-actions">
          <el-button class="btn-cancel" @click="visible = false">关闭</el-button>
          <el-button
            class="btn-confirm"
            type="primary"
            :loading="submitting"
            :disabled="!content"
            @click="submit"
          >
            提交处置
          </el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { disposeAuditPost, getAuditPost, getAuditReasons } from '@/api/audit'
import { buildHandleRequest } from '@/utils/auditUtils'
import { assetUrl } from '@/utils/assetUrl'
import { timeAgo } from '@/utils/timeAgo'
import { emotionTags, labelOf, postStatus as postStatusDict } from '@/stores/dict'
import AdminNumberStepper from '@/components/AdminNumberStepper.vue'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  /** 由跳转带进来的帖子 ID（可选）；有值时打开即自动加载 */
  postId: { type: [String, Number], default: '' },
})
const emit = defineEmits(['update:modelValue', 'disposed'])

const visible = computed({
  get: () => props.modelValue,
  set: (v) => emit('update:modelValue', v),
})

const RESULT_OPTIONS = [
  { value: 'pass', label: '通过' },
  { value: 'limit', label: '限流' },
  { value: 'block', label: '屏蔽' },
  { value: 'ban', label: '封号' },
]

const STATUS_META = {
  published: { label: '已发布', type: 'success' },
  pending: { label: '审核中', type: 'warning' },
  blocked: { label: '已屏蔽', type: 'danger' },
  self_only: { label: '仅自己可见', type: 'info' },
  destroyed: { label: '已销毁', type: 'info' },
  deleted: { label: '已删除', type: 'info' },
}

const postIdInput = ref('')
const content = ref(null)
const loading = ref(false)
const loadFailed = ref(false)
const reasons = ref([])
const submitting = ref(false)

const form = reactive({ result: 'block', reasonCode: '', reasonDetail: '', banDays: 1 })

const statusMeta = computed(() => {
  const s = content.value?.postStatus
  return STATUS_META[s] || { label: labelOf(postStatusDict, s) || '未知', type: 'info' }
})

const emotionLabel = computed(() => {
  const tag = content.value?.emotionTag
  return tag && tag !== 'none' ? labelOf(emotionTags, tag) : ''
})

onMounted(async () => {
  try {
    reasons.value = await getAuditReasons()
  } catch {
    // request 层已提示；提交时缺理由会由后端 10001 兜底
  }
})

watch(
  () => [props.modelValue, props.postId],
  async ([open], oldValue) => {
    if (!open) return
    const wasOpen = Array.isArray(oldValue) ? oldValue[0] : false
    // 每次打开都重置，避免看到上一次处置的残留内容
    if (!wasOpen) {
      content.value = null
      loadFailed.value = false
      Object.assign(form, { result: 'block', reasonCode: '', reasonDetail: '', banDays: 1 })
      postIdInput.value = ''
    }
    const preset = String(props.postId || '')
    if (/^\d+$/.test(preset) && preset !== String(content.value?.targetId || '')) {
      postIdInput.value = preset
      await loadPost()
    }
  },
  { immediate: true },
)

async function loadPost() {
  const id = String(postIdInput.value || '').trim()
  if (!id || !/^\d+$/.test(id)) {
    ElMessage.warning('请输入数字类型的帖子 ID')
    return
  }
  loading.value = true
  loadFailed.value = false
  try {
    content.value = await getAuditPost(id)
    form.reasonCode = ''
    form.reasonDetail = ''
  } catch {
    content.value = null
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (!content.value) return
  if (!form.reasonCode) {
    ElMessage.warning('请选择处置理由')
    return
  }
  if (form.result === 'ban') {
    const days = form.banDays
    if (days == null || !Number.isInteger(days) || days < 0 || days > 365) {
      ElMessage.warning('封号天数需为 0-365 的整数（0 = 永久）')
      return
    }
  }
  submitting.value = true
  try {
    const res = await disposeAuditPost(content.value.targetId, buildHandleRequest(form))
    ElMessage.success(`处置完成：内容状态 ${res.postStatus}${res.notified ? '，已通知作者' : ''}`)
    // 刷新内容状态，让审核员立刻看到结果
    content.value = await getAuditPost(content.value.targetId)
    emit('disposed', res)
  } finally {
    submitting.value = false
  }
}

function onClosed() {
  content.value = null
  loadFailed.value = false
  postIdInput.value = ''
}
</script>

<style scoped>
.modal-body {
  padding-top: 2px;
}

.lookup-row {
  display: flex;
  gap: 10px;
}

.lookup-input {
  width: 220px;
}

.lookup-input :deep(.el-input__wrapper) {
  border-radius: 8px;
  box-shadow: 0 0 0 1px #e5e9f0 inset;
}

.lookup-hint {
  margin: 8px 0 0;
  font-size: 12px;
  color: #98a2b3;
}

.lookup-failed {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 36px 0 28px;
  color: #98a2b3;
  font-size: 13px;
}

.content-card {
  margin-top: 16px;
  padding: 14px 16px;
  border: 1px solid #edf0f4;
  border-radius: 12px;
  background: #fbfcfe;
}

.content-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.content-author {
  font-size: 13px;
  font-weight: 600;
  color: #3d4655;
}

.content-meta {
  font-size: 12px;
  color: #98a2b3;
  white-space: nowrap;
}

.content-text {
  margin: 10px 0 0;
  font-size: 14px;
  line-height: 1.75;
  color: #1f2733;
  white-space: pre-wrap;
  word-break: break-word;
}

.content-images {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 8px;
  margin-top: 10px;
}

.content-image {
  width: 100%;
  aspect-ratio: 1;
  object-fit: cover;
  border-radius: 8px;
  background: #f3f5f8;
}

.content-violations {
  margin: 10px 0 0;
  font-size: 12px;
  color: #b3771f;
}

.emotion-tag {
  --el-tag-bg-color: #eef3fc;
  --el-tag-text-color: #4e74d9;
  --el-tag-border-color: transparent;
  border-radius: 999px;
}

.dispose-form {
  margin-top: 14px;
}

.days-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.days-row .field-head {
  margin-bottom: 0;
}

.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.field-control {
  width: 100%;
}

.lookup-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 42px 0 34px;
  color: #98a2b3;
}

.empty-icon {
  font-size: 30px;
  color: #c7cfdb;
  margin-bottom: 10px;
}

.empty-title {
  margin: 0;
  font-size: 14px;
  color: #5a6474;
}

.empty-desc {
  margin: 6px 0 0;
  font-size: 12px;
  color: #98a2b3;
}

@media (max-width: 640px) {
  .grid-2 {
    grid-template-columns: 1fr;
  }

  .content-images {
    grid-template-columns: repeat(3, 1fr);
  }
}
</style>
