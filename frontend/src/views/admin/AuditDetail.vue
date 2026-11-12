<template>
  <div class="audit-detail">
    <div v-loading="loading" class="detail-body">
      <div v-if="loadFailed" class="list-failed">
        <p class="failed-text">加载失败，请检查网络后重试</p>
        <el-button class="tap-target" type="primary" @click="load">重试</el-button>
      </div>

      <template v-else-if="detail">
        <!-- 内容卡(契约 3.8.2:只渲染匿名身份,无任何真实身份字段) -->
        <div class="section-card">
          <div class="card-head">
            <el-tag :type="priorityMeta(detail.priority).type" size="small">{{ priorityMeta(detail.priority).label }}</el-tag>
            <span class="card-title">{{ detail.displayName }}</span>
            <!-- 阶段四 deferred 收口:渲染情绪标签(后端 AuditPostVO.emotionTag,与 PostDetail 同语义) -->
            <el-tag v-if="emotionLabel" size="small" round class="emotion-tag">{{ emotionLabel }}</el-tag>
            <span class="card-sub">{{ detail.targetType === 'post' ? '帖子' : '评论' }} #{{ detail.targetId }}</span>
            <span class="card-sub" v-if="detail.ipRegion">{{ detail.ipRegion }}</span>
            <span class="card-sub">{{ detail.createdAt ? timeAgo(detail.createdAt) : '' }}</span>
          </div>
          <p class="detail-content">{{ detail.content }}</p>
          <div v-if="detail.images && detail.images.length" class="detail-images">
            <img v-for="(img, i) in detail.images" :key="i" :src="assetUrl(img)" class="detail-image" :alt="`图片 ${i + 1}`" />
          </div>
          <p v-if="detail.previousViolations > 0" class="violations">
            该内容作者历史违规 {{ detail.previousViolations }} 次(仅次数,不含身份)
          </p>
        </div>

        <!-- AI 识别结果(仅供参考,不是结论) -->
        <div v-if="detail.aiLabel" class="section-card ai-card">
          <div class="card-head">
            <span class="card-title">AI 识别结果</span>
            <el-tag size="small" type="info">仅供参考</el-tag>
          </div>
          <p class="ai-score">综合风险分：{{ detail.aiLabel.riskScore }}</p>
          <div v-if="detail.aiLabel.labels && detail.aiLabel.labels.length" class="ai-labels">
            <el-tag v-for="(l, i) in detail.aiLabel.labels" :key="i" size="small" class="ai-label">
              {{ l.label }} {{ l.score }}
            </el-tag>
          </div>
          <p v-if="detail.aiLabel.isFalsePositive" class="fp-hint">已标记为误判</p>
        </div>

        <!-- 历史举报(不含举报人任何信息,契约 3.8.2) -->
        <div v-if="detail.reports && detail.reports.length" class="section-card">
          <div class="card-head">
            <span class="card-title">历史举报({{ detail.reports.length }})</span>
          </div>
          <div v-for="r in detail.reports" :key="r.reportId" class="report-item">
            <el-tag size="small" type="danger" effect="plain">{{ r.reasonName || r.reasonCode }}</el-tag>
            <span class="report-detail">{{ r.reasonDetail || '' }}</span>
            <span class="card-sub">{{ r.createdAt ? timeAgo(r.createdAt) : '' }}</span>
          </div>
        </div>

        <!-- 处置区(契约 3.8.3:理由模板必选;ban 必填天数) -->
        <div class="section-card">
          <div class="card-head">
            <span class="card-title">处置</span>
          </div>
          <el-radio-group v-model="form.result" class="result-group">
            <el-radio-button value="pass">通过</el-radio-button>
            <el-radio-button value="limit">限流</el-radio-button>
            <el-radio-button value="block">屏蔽</el-radio-button>
            <el-radio-button value="ban">封号</el-radio-button>
          </el-radio-group>

          <div v-if="form.result === 'ban'" class="ban-days">
            <span class="field-label">封禁天数(0 = 永久)</span>
            <el-input-number v-model="form.banDays" :min="0" :max="365" />
          </div>

          <div class="field">
            <span class="field-label">处置理由(必选)</span>
            <el-select v-model="form.reasonCode" placeholder="选择理由模板" style="width: 100%">
              <el-option
                v-for="r in reasons"
                :key="r.code"
                :value="r.code"
                :label="r.name"
              >
                <span :class="{ 'pointing-reason': r.code === 'pointing' }">{{ r.name }}</span>
              </el-option>
            </el-select>
          </div>

          <div class="field">
            <span class="field-label">补充说明(选填,最长 500 字)</span>
            <el-input v-model="form.reasonDetail" type="textarea" :rows="2" maxlength="500" placeholder="补充说明会一并告知作者" />
          </div>

          <el-button class="tap-target submit-btn" type="primary" :loading="submitting" @click="submit">
            提交处置
          </el-button>
        </div>
      </template>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getAuditReasons, getAuditTaskDetail, handleAuditTask } from '@/api/audit'
import { buildHandleRequest, priorityMeta } from '@/utils/auditUtils'
import { assetUrl } from '@/utils/assetUrl'
import { timeAgo } from '@/utils/timeAgo'
import { emotionTags, labelOf } from '@/stores/dict'

const route = useRoute()
const router = useRouter()

const detail = ref(null)
const loading = ref(true)
const loadFailed = ref(false)
const reasons = ref([])
const form = ref({ result: 'pass', reasonCode: '', reasonDetail: '', banDays: 1 })
const submitting = ref(false)

// 阶段四 deferred 收口:情绪标签(后端扁平返回 emotionTag;'none' 与缺失均不渲染)
const emotionLabel = computed(() => {
  if (!detail.value || !detail.value.emotionTag || detail.value.emotionTag === 'none') return ''
  return labelOf(emotionTags, detail.value.emotionTag)
})

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    const [d, r] = await Promise.all([getAuditTaskDetail(route.params.id), getAuditReasons()])
    detail.value = d
    reasons.value = r
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (!form.value.reasonCode) {
    ElMessage.warning('请选择处置理由')
    return
  }
  if (form.value.result === 'ban' && (form.value.banDays == null || form.value.banDays < 0)) {
    ElMessage.warning('封号需填写天数(0 = 永久)')
    return
  }
  submitting.value = true
  try {
    // 20006(已被处理)由 request 层 toast 后端 message,页面停留由审核员自行返回
    await handleAuditTask(
      detail.value.taskId,
      buildHandleRequest({
        result: form.value.result,
        reasonCode: form.value.reasonCode,
        reasonDetail: form.value.reasonDetail,
        banDays: form.value.result === 'ban' ? form.value.banDays : null,
      }),
    )
    ElMessage.success('处置完成，已通知作者')
    router.push('/admin/audit')
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<style scoped>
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
  margin-bottom: 10px;
}

.card-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-1);
}

.emotion-tag {
  --el-tag-bg-color: var(--tag-bg);
  --el-tag-border-color: transparent;
  --el-tag-text-color: var(--accent);
  border-radius: 999px;
}

.card-sub {
  color: var(--text-3);
  font-size: 12px;
}

.detail-content {
  font-size: 14px;
  line-height: 1.8;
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
}

.violations {
  margin-top: 10px;
  font-size: 12px;
  color: var(--accent);
}

.ai-card {
  border: 1px dashed var(--border-strong);
}

.ai-score {
  font-size: 14px;
  color: var(--text-1);
}

.ai-labels {
  display: flex;
  gap: 8px;
  margin-top: 8px;
  flex-wrap: wrap;
}

.fp-hint {
  margin-top: 8px;
  font-size: 12px;
  color: var(--text-3);
}

.report-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 0;
  border-bottom: 1px solid var(--border);
}

.report-item:last-child {
  border-bottom: none;
}

.report-detail {
  flex: 1;
  font-size: 13px;
  color: var(--text-2);
}

.result-group {
  margin-bottom: 14px;
}

.field {
  margin-top: 12px;
}

.field-label {
  display: block;
  margin-bottom: 6px;
  font-size: 13px;
  color: var(--text-2);
}

.ban-days {
  margin-bottom: 12px;
  display: flex;
  align-items: center;
  gap: 10px;
}

.pointing-reason {
  color: var(--danger, #f56c6c);
  font-weight: 600;
}

.submit-btn {
  width: 100%;
  margin-top: 16px;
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
</style>
