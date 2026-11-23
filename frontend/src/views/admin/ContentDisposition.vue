<template>
  <div class="content-disposition">
    <div class="toolbar">
      <el-input
        v-model.trim="postIdInput"
        placeholder="输入帖子 ID"
        clearable
        class="id-input"
        @keyup.enter="loadPost"
      />
      <el-button class="tap-target" type="primary" :loading="loading" @click="loadPost">查看</el-button>
      <span class="toolbar-hint">不要求该帖子有审核任务 —— 审核员发现违规内容即可直接处置</span>
    </div>

    <div v-if="loadFailed" class="list-failed">
      <p class="failed-text">加载失败，请检查网络或帖子 ID 是否正确</p>
      <el-button class="tap-target" type="primary" @click="loadPost">重试</el-button>
    </div>

    <template v-else-if="content">
      <!-- 内容卡：审核视角，只有匿名身份，没有任何真实身份字段 -->
      <div class="section-card">
        <div class="card-head">
          <el-tag :type="statusMeta.type" size="small">{{ statusMeta.label }}</el-tag>
          <span class="card-title">{{ content.displayName || '匿名用户' }}</span>
          <el-tag v-if="emotionLabel" size="small" round class="emotion-tag">{{ emotionLabel }}</el-tag>
          <span class="card-sub">帖子 #{{ content.targetId }}</span>
          <span class="card-sub" v-if="content.ipRegion">{{ content.ipRegion }}</span>
          <span class="card-sub">{{ content.createdAt ? timeAgo(content.createdAt) : '' }}</span>
        </div>
        <p class="detail-content">{{ content.content }}</p>
        <div v-if="content.images && content.images.length" class="detail-images">
          <img
            v-for="(img, i) in content.images"
            :key="i"
            :src="assetUrl(img)"
            class="detail-image"
            :alt="`图片 ${i + 1}`"
          />
        </div>
        <p v-if="content.previousViolations > 0" class="violations">
          该作者历史违规 {{ content.previousViolations }} 次（仅次数，不含身份）
        </p>
      </div>

      <!-- 处置区：与任务处置同一套表单（3.8.3 / 3.8.6 请求体一致） -->
      <div class="section-card">
        <div class="card-head"><span class="card-title">处置</span></div>

        <el-radio-group v-model="form.result" class="result-group">
          <el-radio-button value="pass">通过</el-radio-button>
          <el-radio-button value="limit">限流</el-radio-button>
          <el-radio-button value="block">屏蔽</el-radio-button>
          <el-radio-button value="ban">封号</el-radio-button>
        </el-radio-group>

        <div v-if="form.result === 'ban'" class="ban-days">
          <span class="field-label">封禁天数（0 = 永久）</span>
          <el-input-number v-model="form.banDays" :min="0" :max="365" />
        </div>

        <div class="field">
          <span class="field-label">处置理由（必选）</span>
          <el-select v-model="form.reasonCode" placeholder="选择理由模板" style="width: 100%">
            <el-option v-for="r in reasons" :key="r.code" :value="r.code" :label="r.name" />
          </el-select>
        </div>

        <div class="field">
          <span class="field-label">补充说明（选填，最长 500 字）</span>
          <el-input
            v-model="form.reasonDetail"
            type="textarea"
            :rows="2"
            maxlength="500"
            placeholder="补充说明会一并告知作者"
          />
        </div>

        <el-button class="tap-target submit-btn" type="primary" :loading="submitting" @click="submit">
          提交处置
        </el-button>
      </div>
    </template>

    <EmptyState v-else description="输入帖子 ID 后点「查看」，即可查看内容并处置" />

    <div class="quick-tip">
      <span>也可以在「审核队列」里从任务进入处置；AI 高风险内容会自动生成任务。</span>
      <router-link to="/admin/audit" class="back-link">去审核队列</router-link>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { disposeAuditPost, getAuditPost, getAuditReasons } from '@/api/audit'
import { buildHandleRequest } from '@/utils/auditUtils'
import { assetUrl } from '@/utils/assetUrl'
import { timeAgo } from '@/utils/timeAgo'
import { emotionTags, labelOf, postStatus as postStatusDict } from '@/stores/dict'
import EmptyState from '@/components/EmptyState.vue'

const postIdInput = ref('')
const route = useRoute()
const content = ref(null)
const loading = ref(false)
const loadFailed = ref(false)
const reasons = ref([])
const submitting = ref(false)

const form = ref({ result: 'block', reasonCode: '', reasonDetail: '', banDays: 1 })

const STATUS_META = {
  published: { label: '已发布', type: 'success' },
  pending: { label: '审核中', type: 'warning' },
  blocked: { label: '已屏蔽', type: 'danger' },
  self_only: { label: '仅自己可见', type: 'info' },
  destroyed: { label: '已销毁', type: 'info' },
  deleted: { label: '已删除', type: 'info' },
}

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
    // request 层已提示；处置时缺理由会由后端 10001 兜底
  }
  // ⭐ 支持从其他页面带帖子号跳过来（如 AI 识别结果页的「去处置」）
  const preset = route.query.id
  if (preset && /^\d+$/.test(String(preset))) {
    postIdInput.value = String(preset)
    await loadPost()
  }
})

async function loadPost() {
  const id = postIdInput.value
  if (!id || !/^\d+$/.test(id)) {
    ElMessage.warning('请输入数字类型的帖子 ID')
    return
  }
  loading.value = true
  loadFailed.value = false
  try {
    content.value = await getAuditPost(id)
    form.value.reasonCode = ''
    form.value.reasonDetail = ''
  } catch {
    content.value = null
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (!content.value) return
  if (!form.value.reasonCode) {
    ElMessage.warning('请选择处置理由')
    return
  }
  submitting.value = true
  try {
    const res = await disposeAuditPost(content.value.targetId, buildHandleRequest(form.value))
    ElMessage.success(`处置完成：内容状态 ${res.postStatus}${res.notified ? '，已通知作者' : ''}`)
    // 刷新内容状态，让审核员立刻看到结果
    content.value = await getAuditPost(content.value.targetId)
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}

.id-input {
  width: 170px;
}

.toolbar-hint {
  font-size: 12px;
  color: var(--text-3);
}

.section-card {
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 16px;
  margin-bottom: 14px;
}

.card-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.card-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-1);
}

.card-sub {
  font-size: 12px;
  color: var(--text-3);
}

.detail-content {
  margin: 12px 0 0;
  font-size: 15px;
  line-height: 1.7;
  color: var(--text-1);
  white-space: pre-wrap;
  word-break: break-word;
}

.detail-images {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  margin-top: 10px;
}

.detail-image {
  width: 100%;
  aspect-ratio: 1;
  object-fit: cover;
  border-radius: var(--radius-md);
  background: var(--tag-bg);
}

.violations {
  margin: 10px 0 0;
  font-size: 12px;
  color: var(--text-2);
}

.result-group {
  margin: 12px 0;
}

.ban-days,
.field {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 10px;
}

.field {
  flex-direction: column;
  align-items: stretch;
  gap: 6px;
}

.field-label {
  font-size: 13px;
  color: var(--text-2);
}

.submit-btn {
  margin-top: 16px;
  width: 100%;
}

.list-failed {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  padding: 40px 0;
}

.failed-text {
  color: var(--text-3);
  font-size: 13px;
}

.emotion-tag {
  --el-tag-bg-color: var(--tag-bg);
  --el-tag-border-color: transparent;
  --el-tag-text-color: var(--accent);
  border-radius: 999px;
}

.quick-tip {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--text-3);
}

.back-link {
  color: var(--accent);
}
</style>
