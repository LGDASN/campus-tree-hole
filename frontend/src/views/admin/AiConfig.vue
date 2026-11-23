<template>
  <div class="ai-config">
    <header class="page-head">
      <div>
        <h1 class="page-title">AI 配置</h1>
        <p class="page-desc">
          内容识别与暖心回复的运行时开关。AI 是增强能力 —— 关闭后发帖、审核、举报全部正常。
        </p>
      </div>
      <div v-if="form" class="provider-chip">
        <span class="chip-label">服务商</span>
        <span class="chip-value">{{ form.provider }}</span>
        <el-tag size="small" :type="form.apiKeyConfigured ? 'success' : 'info'">
          {{ form.apiKeyConfigured ? 'API Key 已配置' : '未配置 API Key' }}
        </el-tag>
      </div>
    </header>

    <div v-if="loadFailed" class="state-box">
      <p class="state-text">加载失败，请检查网络后重试</p>
      <el-button class="btn-ghost" @click="load">重试</el-button>
    </div>

    <template v-else-if="form">
      <!-- 运行统计：真实聚合，配置调整的依据 -->
      <section class="stat-grid">
        <article v-for="card in statCards" :key="card.label" class="stat-card">
          <p class="stat-label">{{ card.label }}</p>
          <p class="stat-value">{{ card.value }}</p>
          <p class="stat-sub">{{ card.sub }}</p>
        </article>
      </section>

      <!-- 能力开关 -->
      <section class="card">
        <div class="card-head">
          <h2>能力开关</h2>
          <p>出问题时一键停用，不必改代码重启</p>
        </div>

        <div class="switch-row">
          <div class="switch-text">
            <div class="switch-title">AI 内容识别</div>
            <div class="switch-desc">识别风险内容并送入审核队列；关闭后只保留敏感词过滤</div>
          </div>
          <el-switch v-model="form.auditEnabled" />
        </div>

        <div class="switch-row">
          <div class="switch-text">
            <div class="switch-title">AI 自动处置</div>
            <div class="switch-desc">
              风险分达到自动处置阈值时立即限制展示（只改状态、不删数据），并留 urgent 人工复核任务
            </div>
          </div>
          <el-switch v-model="form.autoBlockEnabled" />
        </div>

        <div class="switch-row">
          <div class="switch-text">
            <div class="switch-title">AI 暖心回复</div>
            <div class="switch-desc">对负面情绪帖子生成暖心回复（强制带 AI 标识）</div>
          </div>
          <el-switch v-model="form.replyEnabled" />
        </div>
      </section>

      <div class="two-col">
        <section class="card">
          <div class="card-head">
            <h2>识别阈值</h2>
            <p>两档阈值分别回答「多可疑要请人看」与「多严重不能等」</p>
          </div>

          <div class="slider-block">
            <div class="slider-head">
              <span class="slider-label">人工审核阈值</span>
              <span class="slider-value">{{ formatScore(form.auditThreshold) }}</span>
            </div>
            <el-slider
              :model-value="Number(form.auditThreshold)"
              :min="0.1"
              :max="1"
              :step="0.05"
              :format-tooltip="(v) => Number(v).toFixed(2)"
              @input="onAuditThreshold"
            />
            <p class="slider-hint">风险分 ≥ 该值 → 补建人工审核任务</p>
          </div>

          <div class="slider-block">
            <div class="slider-head">
              <span class="slider-label">自动处置阈值</span>
              <span class="slider-value is-warn">{{ formatScore(form.autoBlockThreshold) }}</span>
            </div>
            <el-slider
              v-model="form.autoBlockThreshold"
              :min="autoBlockMin"
              :max="1"
              :step="0.05"
              :disabled="!form.autoBlockEnabled"
              :format-tooltip="(v) => Number(v).toFixed(2)"
            />
            <p class="slider-hint">
              风险分 ≥ 该值 → 发布后立即限制并转人工复核；不能低于人工审核阈值
            </p>
          </div>
        </section>

        <section class="card">
          <div class="card-head">
            <h2>超时与限额</h2>
            <p>超时越长越可能占满异步线程；限额防止额度被刷爆</p>
          </div>

          <div class="num-grid">
            <label class="num-field">
              <span class="num-label">识别超时</span>
              <el-input-number v-model="form.auditTimeoutMs" :min="1000" :max="10000" :step="500" controls-position="right" class="num-input" />
              <span class="num-unit">ms</span>
            </label>
            <label class="num-field">
              <span class="num-label">回复超时</span>
              <el-input-number v-model="form.replyTimeoutMs" :min="1000" :max="15000" :step="500" controls-position="right" class="num-input" />
              <span class="num-unit">ms</span>
            </label>
            <label class="num-field">
              <span class="num-label">回复日限额</span>
              <el-input-number v-model="form.replyDailyLimit" :min="0" :max="10000" :step="10" controls-position="right" class="num-input" />
              <span class="num-unit">条/天</span>
            </label>
          </div>
          <p class="card-note">日限额填 0 表示不限制；识别超时上限 10s，回复超时上限 15s。</p>
        </section>
      </div>

      <!-- 兜底模板 -->
      <section class="card">
        <div class="card-head">
          <h2>暖心回复兜底模板</h2>
          <p>AI 生成失败时使用，最多 5 条、每条 ≤100 字；为空则回退到内置模板</p>
        </div>
        <div class="template-list">
          <p v-if="!form.fallbackTemplates.length" class="template-empty">
            未配置自定义模板 —— AI 失败时使用内置的按情绪分类文案，页面上不会出现空白回复
          </p>
          <div v-for="(t, i) in form.fallbackTemplates" :key="i" class="template-row">
            <span class="template-index">{{ String(i + 1).padStart(2, '0') }}</span>
            <el-input v-model.trim="form.fallbackTemplates[i]" maxlength="100" placeholder="预置暖心文案" />
            <el-button link type="danger" size="small" @click="form.fallbackTemplates.splice(i, 1)">删除</el-button>
          </div>
        </div>
        <el-button
          v-if="form.fallbackTemplates.length < 5"
          class="template-add"
          link
          type="primary"
          @click="form.fallbackTemplates.push('')"
        >
          + 添加模板
        </el-button>
      </section>

      <div class="two-col">
        <!-- 连通性自检 -->
        <section class="card">
          <div class="card-head">
            <h2>连通性自检</h2>
            <p>用当前 Key 真实请求一次模型，确认网络、Key 与额度</p>
          </div>

          <div class="self-check">
            <el-button class="btn-ghost" :loading="testingConnection" @click="runConnectionTest">
              检测连接
            </el-button>
            <span v-if="!form.apiKeyConfigured" class="key-hint">
              未配置 Key —— 请在部署环境设置 DEEPSEEK_API_KEY
            </span>
          </div>

          <div
            v-if="connectionResult"
            class="result-box"
            :class="connectionResult.reachable ? 'is-ok' : 'is-bad'"
          >
            <span class="result-dot" />
            <div class="result-body">
              <p class="result-title">{{ connectionResult.reachable ? '连通正常' : '当前不可用' }}</p>
              <p class="result-desc">{{ connectionResult.message }}</p>
              <p class="result-meta">
                耗时 {{ connectionResult.latencyMs }} ms · {{ connectionResult.provider }}
              </p>
            </div>
          </div>
        </section>

        <!-- 内容识别试跑 -->
        <section class="card">
          <div class="card-head">
            <h2>内容识别试跑</h2>
            <p>改阈值前先试一条；只读试跑，不会真的处置任何内容</p>
          </div>

          <el-input
            v-model="auditText"
            type="textarea"
            :rows="3"
            maxlength="2000"
            show-word-limit
            resize="none"
            placeholder="粘贴一段帖子正文，看看当前 AI 会给多少风险分"
          />
          <div class="audit-test-actions">
            <el-button class="btn-primary" :loading="testingAudit" @click="runAuditTest">试跑识别</el-button>
          </div>

          <div v-if="auditResult" class="result-box" :class="auditResult.available ? 'is-neutral' : 'is-bad'">
            <template v-if="auditResult.available">
              <div class="score-line">
                <span class="score-value" :class="riskTone">{{ formatScore(auditResult.riskScore) }}</span>
                <span class="score-label">风险分</span>
                <el-tag v-if="auditResult.aboveAutoBlockThreshold" size="small" type="danger">会触发自动处置</el-tag>
                <el-tag v-else-if="auditResult.aboveAuditThreshold" size="small" type="warning">会转人工审核</el-tag>
                <el-tag v-else size="small" type="success">低于阈值</el-tag>
              </div>
              <div class="label-line">
                <span v-for="label in auditResult.labels" :key="label" class="risk-label">{{ label }}</span>
                <span v-if="!auditResult.labels || !auditResult.labels.length" class="risk-label is-empty">未命中违规标签</span>
                <span class="audit-meta">情绪：{{ auditResult.emotion || 'none' }} · 耗时 {{ auditResult.latencyMs }} ms</span>
              </div>
            </template>
            <div v-else class="result-body">
              <p class="result-title">AI 未返回结果</p>
              <p class="result-desc">{{ auditResult.message }}</p>
            </div>
          </div>
        </section>
      </div>

      <!-- 保存条 -->
      <footer class="save-bar">
        <p class="save-hint">
          <template v-if="changedCount > 0">有 {{ changedCount }} 项未保存的改动，保存后立即生效</template>
          <template v-else>配置已保存；修改立即生效，重启后回到部署配置</template>
        </p>
        <div class="save-actions">
          <el-button class="btn-ghost" :loading="resetting" @click="resetDefaults">恢复默认</el-button>
          <el-button class="btn-ghost" :disabled="changedCount === 0" @click="undoChanges">撤销修改</el-button>
          <el-button class="btn-primary" :loading="saving" :disabled="changedCount === 0" @click="save">
            保存配置
          </el-button>
        </div>
      </footer>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getAiConfig,
  getAiConfigStats,
  resetAiConfig,
  testAiAudit,
  testAiConnection,
  updateAiConfig,
} from '@/api/ai'
import { buildAiConfigPayload, countAiConfigChanges, validateAiConfig } from '@/utils/aiConfigRules'

const form = ref(null)
const initial = ref(null)
const stats = ref(null)
const loading = ref(true)
const loadFailed = ref(false)
const saving = ref(false)
const resetting = ref(false)

const testingConnection = ref(false)
const connectionResult = ref(null)
const auditText = ref('')
const testingAudit = ref(false)
const auditResult = ref(null)

const changedCount = computed(() => countAiConfigChanges(form.value, initial.value))

/** 自动处置滑块的左边界：不能低于人工阈值（旧后端缺字段时兜底 0.1） */
const autoBlockMin = computed(() => {
  const v = Number(form.value?.auditThreshold)
  return Number.isFinite(v) ? Math.min(1, Math.max(0.1, v)) : 0.1
})

const statCards = computed(() => {
  const s = stats.value
  return [
    {
      label: '识别记录',
      value: s ? s.totalLabels : '—',
      sub: s ? `今日 +${s.todayLabels}` : '统计加载中',
    },
    {
      label: '达到审核阈值',
      value: s ? s.aboveAuditThreshold : '—',
      sub: s ? `当前阈值 ${formatScore(form.value?.auditThreshold)}` : '统计加载中',
    },
    {
      label: '误判标记',
      value: s ? s.falsePositiveCount : '—',
      sub: s ? `误判率 ${formatPercent(s.falsePositiveRate)}` : '统计加载中',
    },
    {
      label: '平均风险分',
      value: s ? formatScore(s.avgRiskScore) : '—',
      sub: '全部识别记录',
    },
    {
      label: '暖心回复',
      value: s ? s.totalReplies : '—',
      sub: s ? `今日 +${s.todayReplies}` : '统计加载中',
    },
    {
      label: '今日回复额度',
      value: s && s.todayReplyQuotaUsage != null ? formatPercent(s.todayReplyQuotaUsage) : '不限',
      sub: s ? `日限额 ${form.value?.replyDailyLimit ?? '-'}` : '统计加载中',
    },
  ]
})

const riskTone = computed(() => {
  const r = auditResult.value
  if (!r || !r.available) return ''
  const score = Number(r.riskScore)
  const auto = Number(form.value?.autoBlockThreshold ?? 0.9)
  const audit = Number(form.value?.auditThreshold ?? 0.7)
  if (form.value?.autoBlockEnabled && score >= auto) return 'is-danger'
  if (score >= audit) return 'is-warning'
  return 'is-success'
})

function cloneConfig(cfg) {
  const copy = { ...cfg }
  copy.fallbackTemplates = [...(cfg.fallbackTemplates || [])]
  // 兼容旧后端（没有自动处置字段）：给出安全默认值，页面控件不会出现 NaN
  if (copy.auditThreshold == null) copy.auditThreshold = 0.7
  if (copy.autoBlockEnabled == null) copy.autoBlockEnabled = true
  copy.autoBlockThreshold = Math.max(
    Number(copy.autoBlockThreshold ?? 0.9),
    Number(copy.auditThreshold) || 0.7,
  )
  return copy
}

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    const [cfg, st] = await Promise.allSettled([getAiConfig(), getAiConfigStats()])
    if (cfg.status !== 'fulfilled') {
      loadFailed.value = true
      return
    }
    form.value = cloneConfig(cfg.value)
    initial.value = cloneConfig(cfg.value)
    stats.value = st.status === 'fulfilled' ? st.value : null
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function refreshStats() {
  try {
    stats.value = await getAiConfigStats()
  } catch {
    // 统计失败不影响配置本身，页面显示「—」
  }
}

/** 人工阈值上调时同步抬高自动处置阈值，避免出现"自动门槛低于人工门槛"的非法组合 */
function onAuditThreshold(value) {
  const v = Math.round(Number(value) * 100) / 100
  form.value.auditThreshold = v
  if (Number(form.value.autoBlockThreshold) < v) {
    form.value.autoBlockThreshold = v
  }
}

async function save() {
  const errors = validateAiConfig(form.value)
  if (errors.length) {
    ElMessage.warning(errors[0])
    return
  }
  const payload = buildAiConfigPayload(form.value, initial.value)
  if (Object.keys(payload).length === 0) {
    ElMessage.info('没有改动')
    return
  }
  // 空模板不写库（否则 AI 失败时会显示一条空白兜底文案）
  if (payload.fallbackTemplates) {
    payload.fallbackTemplates = payload.fallbackTemplates.filter((t) => (t || '').trim())
  }
  saving.value = true
  try {
    const res = await updateAiConfig(payload)
    if (res?.after) {
      form.value = cloneConfig(res.after)
      initial.value = cloneConfig(res.after)
    } else {
      await load()
    }
    ElMessage.success('已保存，配置立即生效')
    await refreshStats()
  } finally {
    saving.value = false
  }
}

async function resetDefaults() {
  try {
    await ElMessageBox.confirm(
      '将 AI 配置恢复为「本机启动时」的默认值（来自 yml / 环境变量），当前修改会丢失。确认继续？',
      '恢复默认配置',
      { type: 'warning', confirmButtonText: '恢复默认', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  resetting.value = true
  try {
    const res = await resetAiConfig()
    if (res?.after) {
      form.value = cloneConfig(res.after)
      initial.value = cloneConfig(res.after)
    } else {
      await load()
    }
    connectionResult.value = null
    auditResult.value = null
    ElMessage.success('已恢复默认配置')
    await refreshStats()
  } finally {
    resetting.value = false
  }
}

function undoChanges() {
  if (!initial.value) return
  form.value = cloneConfig(initial.value)
  ElMessage.info('已撤销未保存的改动')
}

async function runConnectionTest() {
  testingConnection.value = true
  try {
    connectionResult.value = await testAiConnection()
  } catch {
    connectionResult.value = {
      reachable: false,
      message: '请求失败，请检查后端服务是否正常',
      latencyMs: 0,
      provider: form.value?.provider || '-',
    }
  } finally {
    testingConnection.value = false
  }
}

async function runAuditTest() {
  const text = auditText.value.trim()
  if (!text) {
    ElMessage.warning('请先输入待检文本')
    return
  }
  testingAudit.value = true
  try {
    auditResult.value = await testAiAudit(text)
  } catch {
    auditResult.value = { available: false, message: '试跑失败，请稍后重试' }
  } finally {
    testingAudit.value = false
  }
}

function formatScore(value) {
  if (value == null || value === '') return '—'
  const n = Number(value)
  return Number.isFinite(n) ? n.toFixed(2) : '—'
}

function formatPercent(value) {
  if (value == null) return '—'
  const n = Number(value) * 100
  return Number.isFinite(n) ? `${n.toFixed(1)}%` : '—'
}

onMounted(load)
</script>

<style scoped>
.ai-config {
  --ink-1: #1f2733;
  --ink-2: #5a6474;
  --ink-3: #98a2b3;
  --line: #edf0f4;
  --brand: #4e74d9;
  --brand-hover: #3f63c4;
  --radius-card: 14px;
  --radius-ctl: 8px;

  max-width: 1120px;
  color: var(--ink-1);
}

.page-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 18px;
}

.page-title {
  margin: 0;
  font-size: 20px;
  font-weight: 600;
  letter-spacing: 0.2px;
}

.page-desc {
  margin: 6px 0 0;
  font-size: 13px;
  line-height: 1.7;
  color: var(--ink-3);
}

.provider-chip {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 6px 10px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: #fff;
  white-space: nowrap;
}

.chip-label {
  font-size: 12px;
  color: var(--ink-3);
}

.chip-value {
  font-size: 12px;
  font-weight: 500;
  color: var(--ink-2);
}

/* ---- 统计卡 ---- */
.stat-grid {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 12px;
  margin-bottom: 14px;
}

.stat-card {
  padding: 14px 16px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: #fff;
  box-shadow: 0 1px 2px rgba(16, 24, 40, 0.03);
}

.stat-label {
  margin: 0;
  font-size: 12px;
  color: var(--ink-3);
}

.stat-value {
  margin: 8px 0 0;
  font-size: 22px;
  font-weight: 600;
  line-height: 1.1;
  color: var(--ink-1);
  font-variant-numeric: tabular-nums;
}

.stat-sub {
  margin: 6px 0 0;
  font-size: 11px;
  color: var(--ink-3);
}

/* ---- 卡片 ---- */
.card {
  padding: 18px 20px 20px;
  margin-bottom: 14px;
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: #fff;
  box-shadow: 0 1px 2px rgba(16, 24, 40, 0.04);
}

.card-head {
  margin-bottom: 14px;
}

.card-head h2 {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-1);
}

.card-head p {
  margin: 5px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--ink-3);
}

.card-note {
  margin: 12px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--ink-3);
}

.two-col {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}

.two-col .card {
  margin-bottom: 14px;
}

/* ---- 开关行 ---- */
.switch-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  padding: 12px 0;
  border-top: 1px solid #f5f7fa;
}

.switch-row:first-of-type {
  border-top: none;
  padding-top: 0;
}

.switch-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-1);
}

.switch-desc {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--ink-3);
}

/* ---- 阈值滑块 ---- */
.slider-block {
  padding: 4px 0 10px;
}

.slider-block + .slider-block {
  border-top: 1px solid #f5f7fa;
  padding-top: 14px;
}

.slider-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 4px;
}

.slider-label {
  font-size: 13px;
  color: var(--ink-2);
}

.slider-value {
  font-size: 14px;
  font-weight: 600;
  color: var(--brand);
  font-variant-numeric: tabular-nums;
}

.slider-value.is-warn {
  color: #b3771f;
}

.slider-hint {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--ink-3);
}

/* ---- 数字输入 ---- */
.num-grid {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.num-field {
  display: flex;
  align-items: center;
  gap: 10px;
}

.num-label {
  width: 88px;
  font-size: 13px;
  color: var(--ink-2);
}

.num-input {
  width: 150px;
}

.num-unit {
  font-size: 12px;
  color: var(--ink-3);
}

:deep(.num-input .el-input__wrapper) {
  border-radius: var(--radius-ctl);
}

/* ---- 模板 ---- */
.template-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.template-empty {
  margin: 0;
  padding: 10px 12px;
  border: 1px dashed #e5e9f0;
  border-radius: 8px;
  background: #fafbfc;
  color: var(--ink-3);
  font-size: 12px;
  line-height: 1.6;
}

.template-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.template-index {
  width: 22px;
  font-size: 12px;
  color: var(--ink-3);
  font-variant-numeric: tabular-nums;
}

.template-add {
  margin-top: 10px;
}

/* ---- 自检 / 试跑 ---- */
.self-check {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.key-hint {
  font-size: 12px;
  color: #b3771f;
}

.result-box {
  display: flex;
  gap: 10px;
  margin-top: 14px;
  padding: 12px 14px;
  border-radius: 10px;
  background: #fafbfc;
  border: 1px solid #f0f2f6;
}

.result-box.is-ok {
  background: #f3faf6;
  border-color: #d9efe3;
}

.result-box.is-bad {
  background: #fdf6f5;
  border-color: #f3dedb;
}

.result-box.is-neutral {
  background: #fafbfc;
  border-color: #f0f2f6;
}

.result-dot {
  flex-shrink: 0;
  width: 8px;
  height: 8px;
  margin-top: 6px;
  border-radius: 50%;
  background: #98a2b3;
}

.is-ok .result-dot {
  background: #2e9e6b;
}

.is-bad .result-dot {
  background: #c9655f;
}

.result-body {
  min-width: 0;
}

.result-title {
  margin: 0;
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-1);
}

.result-desc {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 1.65;
  color: var(--ink-2);
  word-break: break-word;
}

.result-meta {
  margin: 6px 0 0;
  font-size: 11px;
  color: var(--ink-3);
}

.audit-test-actions {
  margin-top: 10px;
}

.score-line {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex-wrap: wrap;
}

.score-value {
  font-size: 26px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  color: var(--ink-1);
}

.score-value.is-danger {
  color: #c9655f;
}

.score-value.is-warning {
  color: #b3771f;
}

.score-value.is-success {
  color: #2e9e6b;
}

.score-label {
  font-size: 12px;
  color: var(--ink-3);
}

.label-line {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-top: 8px;
}

.risk-label {
  padding: 2px 8px;
  border-radius: 999px;
  background: #eef1f6;
  color: var(--ink-2);
  font-size: 11px;
}

.risk-label.is-empty {
  background: transparent;
  color: var(--ink-3);
}

.audit-meta {
  margin-left: auto;
  font-size: 11px;
  color: var(--ink-3);
}

/* ---- 保存条 ---- */
.save-bar {
  position: sticky;
  bottom: 0;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 18px;
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: rgba(255, 255, 255, 0.94);
  -webkit-backdrop-filter: blur(6px);
  backdrop-filter: blur(6px);
  box-shadow: 0 6px 20px rgba(16, 24, 40, 0.06);
}

.save-hint {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--ink-3);
}

.save-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.btn-primary {
  height: 34px;
  padding: 0 18px;
  border: none;
  border-radius: var(--radius-ctl);
  background: var(--brand);
  color: #fff;
  font-size: 13px;
  font-weight: 500;
}

.btn-primary:hover,
.btn-primary:focus {
  background: var(--brand-hover);
  color: #fff;
}

.btn-primary.is-disabled,
.btn-primary.is-disabled:hover {
  background: #b9c7ea;
  color: #fff;
}

.btn-ghost {
  height: 34px;
  padding: 0 16px;
  border: 1px solid var(--line);
  border-radius: var(--radius-ctl);
  background: #fff;
  color: var(--ink-2);
  font-size: 13px;
}

.btn-ghost:hover,
.btn-ghost:focus {
  border-color: #cfd7e3;
  background: #fafbfc;
  color: var(--ink-1);
}

/* ---- 失败态 ---- */
.state-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  padding: 56px 0;
}

.state-text {
  margin: 0;
  font-size: 13px;
  color: var(--ink-3);
}

@media (max-width: 1000px) {
  .stat-grid {
    grid-template-columns: repeat(3, 1fr);
  }

  .two-col {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .stat-grid {
    grid-template-columns: repeat(2, 1fr);
  }

  .page-head {
    flex-direction: column;
    align-items: flex-start;
  }

  .save-bar {
    flex-direction: column;
    align-items: stretch;
    gap: 10px;
  }

  .save-actions {
    justify-content: flex-end;
  }
}
</style>
