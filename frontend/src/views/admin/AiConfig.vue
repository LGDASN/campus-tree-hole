<template>
  <div class="ai-config">
    <div class="notice-bar">关闭 AI 后不影响核心功能（发帖 / 审核 / 举报全部正常）—— AI 是增强，不是依赖</div>

    <div v-loading="loading" class="section-card">
      <div v-if="loadFailed" class="list-failed">
        <p class="failed-text">加载失败，请检查网络后重试</p>
        <el-button class="tap-target" type="primary" @click="load">重试</el-button>
      </div>

      <template v-else-if="form">
        <div class="field-row">
          <div class="field-text">
            <div class="field-title">AI 内容识别</div>
            <div class="field-desc">识别风险内容并送入审核队列</div>
          </div>
          <el-switch v-model="form.auditEnabled" />
        </div>

        <div class="field-row">
          <div class="field-text">
            <div class="field-title">AI 暖心回复</div>
            <div class="field-desc">对负面情绪帖子生成暖心回复（带 AI 标识）</div>
          </div>
          <el-switch v-model="form.replyEnabled" />
        </div>

        <div class="field-block">
          <div class="field-title">识别阈值（风险分 ≥ 阈值转人工审核）</div>
          <div class="threshold-row">
            <el-slider v-model="form.auditThreshold" :min="0.1" :max="1" :step="0.05" class="threshold-slider" />
            <span class="threshold-value">{{ form.auditThreshold }}</span>
          </div>
        </div>

        <div class="field-block">
          <div class="field-title">超时与限额</div>
          <div class="num-row">
            <span class="num-label">识别超时(ms)</span>
            <el-input-number v-model="form.auditTimeoutMs" :min="1000" :max="10000" :step="500" />
            <span class="num-label">回复超时(ms)</span>
            <el-input-number v-model="form.replyTimeoutMs" :min="1000" :max="15000" :step="500" />
            <span class="num-label">回复日限额(0=不限)</span>
            <el-input-number v-model="form.replyDailyLimit" :min="0" :max="10000" :step="10" />
          </div>
        </div>

        <div class="field-block">
          <div class="field-title">兜底模板（AI 失败时使用，最多 5 条，每条 ≤100 字）</div>
          <div v-for="(t, i) in form.fallbackTemplates" :key="i" class="template-row">
            <el-input v-model.trim="form.fallbackTemplates[i]" :maxlength="100" placeholder="预置暖心文案" />
            <el-button text type="danger" size="small" @click="form.fallbackTemplates.splice(i, 1)">删除</el-button>
          </div>
          <el-button v-if="form.fallbackTemplates.length < 5" text type="primary" size="small" @click="form.fallbackTemplates.push('')">
            + 添加模板
          </el-button>
        </div>

        <div class="meta-line">
          <span>服务商：{{ form.provider || '-' }}</span>
          <span class="meta-gap">API Key：{{ form.apiKeyConfigured ? '已配置' : '未配置' }}</span>
        </div>

        <el-button class="tap-target save-btn" type="primary" :loading="saving" @click="save">保存配置</el-button>
      </template>
    </div>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getAiConfig, updateAiConfig } from '@/api/ai'
import { validateAiConfig } from '@/utils/aiConfigRules'

const form = ref(null)
const loading = ref(true)
const loadFailed = ref(false)
const saving = ref(false)

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    form.value = await getAiConfig()
    form.value.fallbackTemplates = [...(form.value.fallbackTemplates || [])]
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function save() {
  const errors = validateAiConfig(form.value)
  if (errors.length) {
    ElMessage.warning(errors[0])
    return
  }
  saving.value = true
  try {
    await updateAiConfig({
      auditEnabled: form.value.auditEnabled,
      auditThreshold: form.value.auditThreshold,
      auditTimeoutMs: form.value.auditTimeoutMs,
      replyEnabled: form.value.replyEnabled,
      replyTimeoutMs: form.value.replyTimeoutMs,
      replyDailyLimit: form.value.replyDailyLimit,
      fallbackTemplates: form.value.fallbackTemplates.filter((t) => t.trim()),
    })
    ElMessage.success('已保存')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.notice-bar {
  padding: 10px 14px;
  margin-bottom: 14px;
  border-radius: var(--radius-md);
  background: var(--tag-bg);
  border: 1px solid var(--border);
  color: var(--text-2);
  font-size: 13px;
}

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

.field-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 12px 0;
  border-bottom: 1px solid var(--border);
}

.field-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--text-1);
}

.field-desc {
  margin-top: 3px;
  font-size: 12px;
  color: var(--text-3);
}

.field-block {
  padding: 14px 0;
  border-bottom: 1px solid var(--border);
}

.threshold-row {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-top: 6px;
}

.threshold-slider {
  flex: 1;
}

.threshold-value {
  min-width: 40px;
  text-align: right;
  font-weight: 600;
  color: var(--accent);
}

.num-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 8px;
}

.num-label {
  font-size: 13px;
  color: var(--text-2);
}

.template-row {
  display: flex;
  gap: 8px;
  margin-top: 8px;
}

.meta-line {
  padding: 12px 0;
  font-size: 13px;
  color: var(--text-2);
}

.meta-gap {
  margin-left: 20px;
}

.save-btn {
  width: 100%;
  margin-top: 8px;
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
