<template>
  <el-dialog
    :model-value="modelValue"
    title="举报"
    width="440px"
    append-to-body
    @update:model-value="(v) => emit('update:modelValue', v)"
    @closed="resetState"
  >
    <template v-if="!crisis">
      <ReportReasonPicker v-model="reasonCode" />

      <div v-if="reasonCode === 'self_harm'" class="crisis-hint">
        {{ crisisText }}
      </div>

      <div class="field">
        <span class="field-label">补充说明(选填,最长 500 字)</span>
        <el-input v-model.trim="reasonDetail" type="textarea" :rows="2" maxlength="500" placeholder="请描述具体情况,帮助审核员判断" />
      </div>

      <div class="field">
        <span class="field-label">证据截图(选填,最多 3 张)</span>
        <ImageUpload v-model="evidenceUrls" :max="3" />
      </div>
    </template>

    <template v-else>
      <!-- 危机干预(契约 3.6.2:self_harm 不限制内容,展示援助资源) -->
      <div class="crisis-card">
        <p class="crisis-title">我们注意到你选择了「自伤/自杀倾向」</p>
        <p class="crisis-text">{{ crisisText }}</p>
        <p class="crisis-note">这条内容不会被限制展示。如果你正处于危机中,请立即联系身边可信任的人或拨打援助热线。</p>
      </div>
    </template>

    <template #footer>
      <template v-if="!crisis">
        <el-button @click="emit('update:modelValue', false)">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">提交举报</el-button>
      </template>
      <el-button v-else type="primary" @click="closeAll">知道了</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { submitReport } from '@/api/report'
import ReportReasonPicker from '@/components/ReportReasonPicker.vue'
import ImageUpload from '@/components/ImageUpload.vue'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  targetType: { type: String, required: true }, // post / comment
  targetId: { type: [Number, String], required: true },
})
const emit = defineEmits(['update:modelValue', 'submitted'])

const CRISIS_TEXT =
  '如果你或身边的人正面临心理危机，可拨打全国心理援助热线 12356，或联系学校心理中心。我们不会限制这条内容，只希望你能得到帮助。'

// 阶段六 minor ⑨:热线文案以服务端 helpText 为准,缺失时回退前端兜底
const crisisText = ref(CRISIS_TEXT)

const reasonCode = ref('')
const reasonDetail = ref('')
const evidenceUrls = ref([])
const submitting = ref(false)
const crisis = ref(false)

// 任何关闭路径(X/ESC/遮罩/取消/提交/危机卡)都会触发 el-dialog 的 @closed,
// 统一重置:防止危机卡"卡死"下次打开、防止上一目标的选择与证据被带到下一目标(评审 Important #1)
function resetState() {
  crisis.value = false
  reasonCode.value = ''
  reasonDetail.value = ''
  evidenceUrls.value = []
}

function closeAll() {
  resetState()
  emit('update:modelValue', false)
}

async function submit() {
  if (!reasonCode.value) {
    ElMessage.warning('请选择举报理由')
    return
  }
  submitting.value = true
  try {
    const res = await submitReport({
      targetType: props.targetType,
      targetId: props.targetId,
      reasonCode: reasonCode.value,
      reasonDetail: reasonDetail.value || undefined,
      evidenceUrls: evidenceUrls.value.map((i) => i.url),
    })
    if (res.crisisIntervention) {
      crisisText.value = res.helpText || CRISIS_TEXT // 危机干预:展示援助资源,不限制内容
      crisis.value = true
    } else {
      ElMessage.success(res.merged ? '举报已受理(与他人举报合并处理)' : '举报已受理')
      closeAll()
    }
    emit('submitted')
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.field {
  margin-top: 14px;
}

.field-label {
  display: block;
  margin-bottom: 6px;
  font-size: 13px;
  color: var(--text-2);
}

.crisis-hint {
  margin-top: 12px;
  padding: 10px 14px;
  border-radius: var(--radius-md);
  background: color-mix(in srgb, var(--danger, #f56c6c) 8%, transparent);
  border: 1px solid color-mix(in srgb, var(--danger, #f56c6c) 30%, transparent);
  color: var(--text-1);
  font-size: 13px;
  line-height: 1.7;
}

.crisis-card {
  padding: 8px 0;
}

.crisis-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-1);
  margin: 0 0 10px;
}

.crisis-text {
  font-size: 14px;
  line-height: 1.8;
  color: var(--text-1);
  margin: 0 0 10px;
}

.crisis-note {
  font-size: 12px;
  color: var(--text-3);
  margin: 0;
}
</style>
