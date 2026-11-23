<template>
  <div class="content settings-page">
    <header class="page-head">
      <h1 class="page-title">隐私设置</h1>
      <p class="page-desc">通知只与你自己的树洞有关，随时可以调整。</p>
    </header>

    <div v-loading="loading" class="settings-card">
      <div v-if="loadFailed" class="state-box">
        <p class="state-text">设置加载失败，请检查网络后重试</p>
        <el-button class="btn-ghost" @click="load">重试</el-button>
      </div>

      <template v-else>
        <div class="setting-row">
          <div class="setting-text">
            <div class="setting-label">点赞通知</div>
            <div class="setting-desc">有人赞了我的树洞时提醒我</div>
          </div>
          <el-switch v-model="prefs.likeNotify" class="precise-switch" />
        </div>

        <div class="setting-row">
          <div class="setting-text">
            <div class="setting-label">收藏通知</div>
            <div class="setting-desc">有人收藏了我的树洞时提醒我</div>
          </div>
          <el-switch v-model="prefs.favoriteNotify" class="precise-switch" />
        </div>

        <div class="setting-row">
          <div class="setting-text">
            <div class="setting-label">评论通知</div>
            <div class="setting-desc">有人评论了我的树洞时提醒我</div>
          </div>
          <el-switch v-model="prefs.commentNotify" class="precise-switch" />
        </div>

        <!-- ⭐ 不可关闭项：不隐藏、不报错，而是"置灰 + 明确标注为什么关不掉" -->
        <div class="setting-row is-locked">
          <div class="setting-text">
            <div class="setting-label">
              审核结果通知
              <span class="lock-chip">必需</span>
            </div>
            <div class="setting-desc">审核结果属于必要告知，不可关闭</div>
          </div>
          <el-switch v-model="auditNotify" class="precise-switch" disabled />
        </div>

        <footer class="save-bar">
          <p class="save-hint">修改后点保存生效。</p>
          <el-button class="btn-primary" :loading="saving" @click="save">保存设置</el-button>
        </footer>
      </template>
    </div>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getMe, updatePrivacy } from '@/api/user'
import { buildPrivacyPayload, prefsFromMe, DEFAULTS } from './privacyStore'

// 初值来自后端（GET /user/me 的三项偏好），不再用 localStorage 镜像：
// 镜像方案在换设备/清缓存后会显示默认值，与后端真实值不一致（P1-C2）。
const prefs = ref({ ...DEFAULTS })
const loading = ref(true)
const loadFailed = ref(false)
const saving = ref(false)
// 审核结果通知恒开（3.1.9）：渲染为置灰不可操作，而非隐藏
const auditNotify = ref(true)

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    prefs.value = prefsFromMe(await getMe())
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

onMounted(load)

async function save() {
  saving.value = true
  try {
    await updatePrivacy(buildPrivacyPayload(prefs.value))
    ElMessage.success('已保存')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
/* ===== 基调：浅白 + 低饱和蓝 + 柔和圆角 + 充足留白 ===== */
.settings-page {
  --ink-1: #1f2733;
  --ink-2: #5a6474;
  --ink-3: #98a2b3;
  --line: #edf0f4;
  --brand: #4e74d9;
  --brand-hover: #3f63c4;
  --radius-card: 14px;
  --radius-ctl: 8px;

  max-width: 880px;
  color: var(--ink-1);
}

.page-head {
  margin-bottom: 14px;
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
  color: var(--ink-3);
}

.settings-card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  box-shadow: 0 1px 2px rgba(16, 24, 40, 0.04);
  padding: 6px 20px 16px;
  min-height: 180px;
}

/* ===== 每一项独立分区（行间细线，行内宽松留白） ===== */
.setting-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  padding: 18px 2px;
  border-bottom: 1px solid #f3f5f8;
}

.setting-row:last-of-type {
  border-bottom: none;
}

.setting-label {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 15px;
  font-weight: 600;
  color: var(--ink-1);
}

.setting-desc {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--ink-3);
}

/* 不可关闭项：弱化但可见，并说明原因（而不是隐藏或让人反复点） */
.setting-row.is-locked {
  opacity: 0.78;
}

.is-locked .setting-label {
  color: var(--ink-2);
}

.lock-chip {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 7px;
  border-radius: 6px;
  background: #f3f5f8;
  color: var(--ink-3);
  font-size: 11px;
  font-weight: 400;
}

/* ===== 开关：圆润、精致、低饱和 ===== */
.precise-switch {
  --el-switch-on-color: var(--brand);
  --el-switch-off-color: #d9e0ea;
  flex: none;
}

:deep(.precise-switch .el-switch__core) {
  min-width: 42px;
  height: 22px;
  border-radius: 999px;
  border: none;
}

:deep(.precise-switch .el-switch__core .el-switch__action) {
  width: 18px;
  height: 18px;
  background: #fff;
  box-shadow: 0 1px 3px rgba(16, 24, 40, 0.18);
}

:deep(.precise-switch.is-disabled) {
  opacity: 0.55;
}

/* ===== 保存条：右对齐，不铺满整张卡 ===== */
.save-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-top: 6px;
  padding-top: 14px;
  border-top: 1px solid #f3f5f8;
}

.save-hint {
  margin: 0;
  font-size: 12px;
  color: var(--ink-3);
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
  padding: 48px 0;
}

.state-text {
  margin: 0;
  font-size: 13px;
  color: var(--ink-3);
}

@media (max-width: 720px) {
  .save-bar {
    flex-direction: column;
    align-items: stretch;
    gap: 10px;
  }
}
</style>
