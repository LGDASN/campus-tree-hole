<template>
  <div class="param-page">
    <header class="page-head">
      <div>
        <h1 class="page-title">参数配置</h1>
        <p class="page-desc">这里的改动会影响全站用户，保存前会再确认一次。</p>
      </div>
    </header>

    <div v-loading="loading" class="page-body">
      <div v-if="loadFailed" class="state-box">
        <p class="state-text">加载失败，请检查网络后重试</p>
        <el-button class="btn-ghost" @click="load">重试</el-button>
      </div>

      <template v-else-if="form">
        <!-- 分组一：内容寿命 -->
        <section class="group">
          <div class="group-head">
            <h2>内容寿命</h2>
            <p>决定一条树洞默认能活多久</p>
          </div>

          <div class="item-grid">
            <article class="item-card item-card-wide">
              <div class="item-text">
                <h3>TTL 档位</h3>
                <p>发帖页可选的销毁时长。这里增删档位后，发布页会立即按新档位渲染（后端同时校验）</p>
              </div>
              <div class="chip-row">
                <span v-for="(v, i) in form.ttlOptions" :key="v" class="chip chip-editable">
                  {{ ttlLabelOf(v) }}
                  <button
                    type="button"
                    class="chip-remove"
                    title="移除该档位"
                    :disabled="form.ttlOptions.length <= 1"
                    @click="removeTtlOption(i)"
                  >
                    ×
                  </button>
                </span>
                <span v-if="!form.ttlOptions.includes(0)" class="chip is-missing">缺少「永久」</span>
              </div>
              <div class="ttl-add-row">
                <el-input-number
                  v-model="newTtlHours"
                  :min="1"
                  :max="720"
                  :step="1"
                  controls-position="right"
                  class="ctl ctl-number ttl-hours"
                />
                <span class="ttl-add-unit">小时</span>
                <el-button class="ttl-add-btn" :disabled="form.ttlOptions.length >= 5" @click="addTtlOption">
                  添加档位
                </el-button>
                <el-button class="ttl-add-btn" :disabled="form.ttlOptions.includes(0)" @click="addPermanentOption">
                  添加「永久」
                </el-button>
                <span class="ttl-add-hint">最多 5 个档位，且必须包含「永久」</span>
              </div>
            </article>

            <article class="item-card">
              <div class="item-text">
                <h3>默认 TTL</h3>
                <p>新帖未主动选择时的销毁时长，必须是上方档位之一</p>
              </div>
              <el-select v-model="form.defaultTtl" class="ctl ctl-select">
                <el-option v-for="v in form.ttlOptions" :key="v" :value="v" :label="ttlLabelOf(v)" />
              </el-select>
            </article>
          </div>
        </section>

        <!-- 分组二：限流 -->
        <section class="group">
          <div class="group-head">
            <h2>限流阈值</h2>
            <p>数值越大越宽松；误填过小会让用户无法操作</p>
          </div>

          <div class="item-grid">
            <article class="item-card">
              <div class="item-text">
                <h3>发帖限流</h3>
                <p>每用户每小时 / 每天最多发帖数</p>
              </div>
              <div class="ctl-row">
                <label class="ctl-field">
                  <span class="ctl-label">每小时</span>
                  <el-input-number
                    v-model="form.postRateLimit.perHour"
                    :min="1"
                    :max="1000"
                    controls-position="right"
                    class="ctl ctl-number"
                  />
                </label>
                <label class="ctl-field">
                  <span class="ctl-label">每天</span>
                  <el-input-number
                    v-model="form.postRateLimit.perDay"
                    :min="1"
                    :max="1000"
                    controls-position="right"
                    class="ctl ctl-number"
                  />
                </label>
              </div>
            </article>

            <article class="item-card">
              <div class="item-text">
                <h3>评论限流</h3>
                <p>每用户每小时最多评论数</p>
              </div>
              <div class="ctl-row">
                <label class="ctl-field">
                  <span class="ctl-label">每小时</span>
                  <el-input-number
                    v-model="form.commentRateLimit.perHour"
                    :min="1"
                    :max="1000"
                    controls-position="right"
                    class="ctl ctl-number"
                  />
                </label>
              </div>
            </article>

            <article class="item-card">
              <div class="item-text">
                <h3>举报限流</h3>
                <p>每用户每小时最多举报数</p>
              </div>
              <div class="ctl-row">
                <label class="ctl-field">
                  <span class="ctl-label">每小时</span>
                  <el-input-number
                    v-model="form.reportRateLimit.perHour"
                    :min="1"
                    :max="1000"
                    controls-position="right"
                    class="ctl ctl-number"
                  />
                </label>
              </div>
            </article>

            <article class="item-card">
              <div class="item-text">
                <h3>搜索限流</h3>
                <p>每用户每分钟最多搜索次数</p>
              </div>
              <div class="ctl-row">
                <label class="ctl-field">
                  <span class="ctl-label">每分钟</span>
                  <el-input-number
                    v-model="form.searchRateLimit.perMinute"
                    :min="1"
                    :max="1000"
                    controls-position="right"
                    class="ctl ctl-number"
                  />
                </label>
              </div>
            </article>

            <article class="item-card">
              <div class="item-text">
                <h3>上传限流</h3>
                <p>每用户每分钟最多上传图片数</p>
              </div>
              <div class="ctl-row">
                <label class="ctl-field">
                  <span class="ctl-label">每小时</span>
                  <el-input-number
                    v-model="form.uploadRateLimit.perMinute"
                    :min="1"
                    :max="1000"
                    controls-position="right"
                    class="ctl ctl-number"
                  />
                </label>
              </div>
            </article>

            <article class="item-card">
              <div class="item-text">
                <h3>换昵称限流</h3>
                <p>每用户每分钟最多重新生成匿名身份的次数</p>
              </div>
              <div class="ctl-row">
                <label class="ctl-field">
                  <span class="ctl-label">每分钟</span>
                  <el-input-number
                    v-model="form.regenerateLimit.perMinute"
                    :min="1"
                    :max="1000"
                    controls-position="right"
                    class="ctl ctl-number"
                  />
                </label>
              </div>
            </article>
          </div>
        </section>

        <!-- 分组三：AI -->
        <section class="group">
          <div class="group-head">
            <h2>AI 识别</h2>
            <p>与「AI 配置」页同源，改一处两边一致</p>
          </div>

          <div class="item-grid">
            <article class="item-card item-card-wide">
              <div class="item-text">
                <h3>AI 识别阈值</h3>
                <p>风险分 ≥ 该值时补建人工审核任务</p>
              </div>
              <div class="slider-row">
                <el-slider
                  v-model="form.aiAuditThreshold"
                  :min="0.1"
                  :max="1"
                  :step="0.05"
                  class="ctl ctl-slider"
                />
                <span class="slider-value">{{ Number(form.aiAuditThreshold).toFixed(2) }}</span>
              </div>
            </article>
          </div>
        </section>

        <footer class="save-bar">
          <p class="save-hint">
            <template v-if="changedCount > 0">有 {{ changedCount }} 项未保存的改动；保存后立即生效</template>
            <template v-else>参数已保存；限流阈值会影响全站体验，请谨慎调整</template>
          </p>
          <div class="save-actions">
            <el-button class="btn-ghost" :loading="resetting" @click="resetDefaults">恢复默认</el-button>
            <el-button class="btn-ghost" :disabled="changedCount === 0" @click="undoChanges">撤销修改</el-button>
            <el-button class="btn-primary" :loading="saving" :disabled="changedCount === 0" @click="save">
              保存参数
            </el-button>
          </div>
        </footer>
      </template>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getParams, resetParams, updateParams } from '@/api/admin'
import { buildParamsPayload, validateLimit, validateParams } from '@/utils/paramRules'
import { ttlLabelOf } from '@/utils/ttlOptions'

const form = ref(null)
const initial = ref(null)
const loading = ref(true)
const loadFailed = ref(false)
const saving = ref(false)
const resetting = ref(false)

/** 新增 TTL 档位的输入（小时） */
const newTtlHours = ref(2)

/** 未保存改动项数（与提交逻辑共用同一份 diff，避免"提示有改动但保存说没改动"） */
const changedCount = computed(() =>
  form.value && initial.value ? Object.keys(buildParamsPayload(form.value, initial.value)).length : 0,
)

function applyConfig(data) {
  form.value = JSON.parse(JSON.stringify(data)) // 深拷贝:对象字段(限流)独立引用
  initial.value = JSON.parse(JSON.stringify(data))
}

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    applyConfig(await getParams())
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

/** 档位排序：按秒数升序，「永久」(0) 固定放最后 */
function sortTtlOptions() {
  const list = form.value.ttlOptions
  list.sort((a, b) => (a === 0 ? Number.MAX_SAFE_INTEGER : a) - (b === 0 ? Number.MAX_SAFE_INTEGER : b))
}

function addTtlOption() {
  const hours = Number(newTtlHours.value)
  if (!Number.isFinite(hours) || hours <= 0) {
    ElMessage.warning('请输入大于 0 的小时数')
    return
  }
  const seconds = Math.round(hours * 3600)
  if (form.value.ttlOptions.includes(seconds)) {
    ElMessage.warning('该档位已存在')
    return
  }
  if (form.value.ttlOptions.length >= 5) {
    ElMessage.warning('最多 5 个 TTL 档位')
    return
  }
  form.value.ttlOptions.push(seconds)
  sortTtlOptions()
}

function addPermanentOption() {
  if (form.value.ttlOptions.includes(0)) return
  if (form.value.ttlOptions.length >= 5) {
    ElMessage.warning('最多 5 个 TTL 档位')
    return
  }
  form.value.ttlOptions.push(0)
  sortTtlOptions()
}

function removeTtlOption(index) {
  const value = form.value.ttlOptions[index]
  if (form.value.ttlOptions.length <= 1) {
    ElMessage.warning('至少保留一个 TTL 档位')
    return
  }
  if (value === form.value.defaultTtl) {
    ElMessage.warning('该档位是默认 TTL，请先修改默认 TTL 再移除')
    return
  }
  form.value.ttlOptions.splice(index, 1)
}

function undoChanges() {
  if (!initial.value) return
  applyConfig(initial.value)
  ElMessage.info('已撤销未保存的改动')
}

async function resetDefaults() {
  try {
    await ElMessageBox.confirm(
      '将 TTL 档位、默认 TTL、各项限流与 AI 阈值恢复为「本机启动时」的默认值（来自 yml）。确认继续？',
      '恢复默认参数',
      { type: 'warning', confirmButtonText: '恢复默认', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  resetting.value = true
  try {
    const res = await resetParams()
    if (res?.after) {
      applyConfig(res.after)
    } else {
      await load()
    }
    ElMessage.success('已恢复默认参数')
  } finally {
    resetting.value = false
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
    ...validateLimit(form.value.uploadRateLimit.perMinute),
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
    // 后端返回 {before, after}：直接用 after 刷新，避免再发一次 GET（也避免读到别人刚改的值）
    const res = await updateParams(payload)
    if (res?.after) {
      applyConfig(res.after)
    } else {
      await load()
    }
    ElMessage.success('参数已生效')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
/* ===== 基调：浅灰白底、低饱和蓝、每项一张小卡 ===== */
.param-page {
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

/* ===== 分组 ===== */
.group {
  margin-bottom: 26px;
}

.group-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 10px;
  padding-left: 2px;
}

.group-head h2 {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-1);
}

.group-head p {
  margin: 0;
  font-size: 12px;
  color: var(--ink-3);
}

/* ===== 每项一张小卡 ===== */
.item-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(330px, 1fr));
  gap: 12px;
}

.item-card {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 16px 18px 18px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  box-shadow: 0 1px 2px rgba(16, 24, 40, 0.04);
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.item-card:hover {
  border-color: #dfe6f2;
  box-shadow: 0 4px 14px rgba(16, 24, 40, 0.06);
}

.item-card-wide {
  grid-column: 1 / -1;
}

.item-text h3 {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-1);
}

.item-text p {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--ink-3);
}

/* ===== 控件：统一高度与圆角 ===== */
.ctl {
  width: 100%;
}

.ctl-select {
  max-width: 260px;
}

.ctl-number {
  width: 128px;
}

.ctl-row {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
}

.ctl-field {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ctl-label {
  font-size: 12px;
  color: var(--ink-3);
}

/* 数字增减器：去掉厚重的默认按钮，改为右侧细控件 */
:deep(.ctl-number .el-input__wrapper) {
  padding-right: 2px;
  border-radius: var(--radius-ctl);
}

:deep(.ctl-number .el-input-number__increase),
:deep(.ctl-number .el-input-number__decrease) {
  width: 24px;
  border: none;
  background: transparent;
  color: #8f9bb3;
  font-size: 11px;
}

:deep(.ctl-number .el-input-number__increase:hover),
:deep(.ctl-number .el-input-number__decrease:hover) {
  color: var(--brand);
  background: #eef3fc;
}

/* 滑块：细轨 + 精致滑钮 */
.slider-row {
  display: flex;
  align-items: center;
  gap: 16px;
}

.ctl-slider {
  flex: 1;
  margin: 0 6px;
}

:deep(.ctl-slider .el-slider__runway) {
  height: 4px;
  border-radius: 999px;
  background: #eef1f6;
}

:deep(.ctl-slider .el-slider__bar) {
  height: 4px;
  border-radius: 999px;
  background: var(--brand);
}

:deep(.ctl-slider .el-slider__button) {
  width: 14px;
  height: 14px;
  border: 2px solid #fff;
  background: var(--brand);
  box-shadow: 0 1px 4px rgba(16, 24, 40, 0.18);
}

:deep(.ctl-slider .el-slider__button-wrapper) {
  top: -15px;
}

.slider-value {
  min-width: 44px;
  text-align: right;
  font-size: 14px;
  font-weight: 600;
  color: var(--brand);
  font-variant-numeric: tabular-nums;
}

/* ===== TTL 档位：柔和胶囊 ===== */
.chip-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.chip {
  display: inline-flex;
  align-items: center;
  height: 26px;
  padding: 0 10px;
  border-radius: 6px;
  background: #f3f5f8;
  color: var(--ink-2);
  font-size: 12px;
}

/* 可编辑档位：胶囊内带一个极轻的移除按钮 */
.chip-editable {
  gap: 6px;
  padding-right: 4px;
  border: 1px solid #e8ecf3;
  background: #fff;
}

.chip-remove {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 16px;
  height: 16px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: #a4adbb;
  font-size: 13px;
  line-height: 1;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.chip-remove:hover:not(:disabled) {
  background: #fdf0ef;
  color: #c9655f;
}

.chip-remove:disabled {
  opacity: 0.3;
  cursor: not-allowed;
}

.chip.is-missing {
  background: #fdf4e7;
  color: #b3771f;
}

.ttl-add-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 12px;
}

.ttl-hours {
  width: 110px;
}

.ttl-add-unit {
  font-size: 12px;
  color: var(--ink-3);
}

.ttl-add-btn {
  height: 32px;
  padding: 0 14px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: #fff;
  color: var(--ink-2);
  font-size: 13px;
}

.ttl-add-btn:hover,
.ttl-add-btn:focus {
  border-color: #cfd7e3;
  color: var(--brand);
  background: #fafbfc;
}

.ttl-add-hint {
  font-size: 12px;
  color: var(--ink-3);
}

/* ===== 保存条：右对齐，不铺满 ===== */
.save-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 18px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  box-shadow: 0 1px 2px rgba(16, 24, 40, 0.04);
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
  flex-shrink: 0;
  gap: 10px;
}

/* ===== 按钮 ===== */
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

.btn-ghost {
  height: 34px;
  padding: 0 16px;
  border-radius: var(--radius-ctl);
  border: 1px solid var(--line);
  background: #fff;
  color: var(--ink-2);
  font-size: 13px;
}

/* ===== 失败态 ===== */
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

@media (max-width: 720px) {
  .item-grid {
    grid-template-columns: 1fr;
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
