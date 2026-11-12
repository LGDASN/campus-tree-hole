<template>
  <div class="param-config">
    <div v-loading="loading" class="section-card">
      <div v-if="loadFailed" class="list-failed">
        <p class="failed-text">加载失败，请检查网络后重试</p>
        <el-button class="tap-target" type="primary" @click="load">重试</el-button>
      </div>

      <template v-else-if="form">
        <div class="field-block">
          <div class="field-title">TTL 档位(由管理员维护)</div>
          <div class="ttl-options">
            <el-tag v-for="v in form.ttlOptions" :key="v" size="small" round class="ttl-tag">{{ ttlLabelOf(v) }}</el-tag>
          </div>
        </div>

        <div class="field-block">
          <div class="field-title">默认 TTL(新帖未选择时的销毁时长)</div>
          <el-select v-model="form.defaultTtl" style="width: 200px">
            <el-option v-for="v in form.ttlOptions" :key="v" :value="v" :label="ttlLabelOf(v)" />
          </el-select>
        </div>

        <div class="field-block">
          <div class="field-title">发帖限流(每小时 / 每天)</div>
          <div class="num-row">
            <el-input-number v-model="form.postRateLimit.perHour" :min="1" :max="1000" />
            <el-input-number v-model="form.postRateLimit.perDay" :min="1" :max="1000" />
          </div>
        </div>

        <div class="field-block">
          <div class="field-title">评论限流(每小时)</div>
          <div class="num-row">
            <el-input-number v-model="form.commentRateLimit.perHour" :min="1" :max="1000" />
          </div>
        </div>

        <div class="field-block">
          <div class="field-title">举报限流(每小时) / 搜索限流(每分钟) / 上传限流(每小时) / 换昵称限流(每分钟)</div>
          <div class="num-row">
            <el-input-number v-model="form.reportRateLimit.perHour" :min="1" :max="1000" />
            <el-input-number v-model="form.searchRateLimit.perMinute" :min="1" :max="1000" />
            <el-input-number v-model="form.uploadRateLimit.perHour" :min="1" :max="1000" />
            <el-input-number v-model="form.regenerateLimit.perMinute" :min="1" :max="1000" />
          </div>
        </div>

        <div class="field-block">
          <div class="field-title">AI 识别阈值(与 AI 配置页同源)</div>
          <div class="threshold-row">
            <el-slider v-model="form.aiAuditThreshold" :min="0.1" :max="1" :step="0.05" class="threshold-slider" />
            <span class="threshold-value">{{ form.aiAuditThreshold }}</span>
          </div>
        </div>

        <el-button class="tap-target save-btn" type="primary" :loading="saving" @click="save">保存参数</el-button>
      </template>
    </div>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getParams, updateParams } from '@/api/admin'
import { buildParamsPayload, validateLimit, validateParams } from '@/utils/paramRules'
import { ttlLabelOf } from '@/utils/ttlOptions'

const form = ref(null)
const initial = ref(null)
const loading = ref(true)
const loadFailed = ref(false)
const saving = ref(false)

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    const d = await getParams()
    form.value = JSON.parse(JSON.stringify(d)) // 深拷贝:对象字段(限流)独立引用
    initial.value = JSON.parse(JSON.stringify(d))
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function save() {
  const errors = [
    ...validateParams({ ttlOptions: form.value.ttlOptions, defaultTtl: form.value.defaultTtl }),
    ...validateLimit(form.value.postRateLimit.perHour),
    ...validateLimit(form.value.postRateLimit.perDay),
    ...validateLimit(form.value.commentRateLimit.perHour),
    ...validateLimit(form.value.reportRateLimit.perHour),
    ...validateLimit(form.value.searchRateLimit.perMinute),
    ...validateLimit(form.value.uploadRateLimit.perHour),
    ...validateLimit(form.value.regenerateLimit.perMinute),
  ]
  if (errors.length) {
    ElMessage.warning(errors[0])
    return
  }
  const payload = buildParamsPayload(form.value, initial.value)
  if (Object.keys(payload).length === 0) {
    ElMessage.info('没有改动')
    return
  }
  // 文档 3.11.5:限流阈值影响全站,保存前二次确认
  try {
    await ElMessageBox.confirm('限流阈值影响全站用户体验，确认保存这些参数？', '二次确认', {
      type: 'warning',
      confirmButtonText: '确认保存',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  saving.value = true
  try {
    await updateParams(payload)
    ElMessage.success('参数已生效')
    await load()
  } finally {
    saving.value = false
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
  padding: 20px;
  min-height: 160px;
}

.field-block {
  padding: 14px 0;
  border-bottom: 1px solid var(--border);
}

.field-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--text-1);
  margin-bottom: 10px;
}

.ttl-options {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.ttl-tag {
  --el-tag-bg-color: var(--tag-bg);
  --el-tag-border-color: transparent;
  --el-tag-text-color: var(--text-2);
}

.num-row {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
}

.threshold-row {
  display: flex;
  align-items: center;
  gap: 14px;
}

.threshold-slider {
  flex: 1;
  max-width: 420px;
}

.threshold-value {
  min-width: 40px;
  text-align: right;
  font-weight: 600;
  color: var(--accent);
}

.save-btn {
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
