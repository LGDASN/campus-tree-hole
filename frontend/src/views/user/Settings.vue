<template>
  <div class="content">
    <h3 class="page-title">隐私设置</h3>

    <div class="detail-card">
      <div class="setting-row">
        <div class="setting-text">
          <div class="setting-label">点赞通知</div>
          <div class="setting-desc">有人赞了我的树洞时提醒我</div>
        </div>
        <el-switch v-model="prefs.likeNotify" />
      </div>

      <div class="setting-row">
        <div class="setting-text">
          <div class="setting-label">收藏通知</div>
          <div class="setting-desc">有人收藏了我的树洞时提醒我</div>
        </div>
        <el-switch v-model="prefs.favoriteNotify" />
      </div>

      <div class="setting-row">
        <div class="setting-text">
          <div class="setting-label">评论通知</div>
          <div class="setting-desc">有人评论了我的树洞时提醒我</div>
        </div>
        <el-switch v-model="prefs.commentNotify" />
      </div>

      <div class="setting-row">
        <div class="setting-text">
          <div class="setting-label">审核结果通知</div>
          <div class="setting-desc">审核结果属于必要告知，不可关闭</div>
        </div>
        <!-- 接口文档 3.1.9：审核通知恒为 true，渲染为置灰不可操作（而非隐藏） -->
        <el-switch v-model="auditNotify" disabled />
      </div>

      <el-button class="save-btn tap-target" type="primary" :loading="saving" @click="save">
        保存设置
      </el-button>
    </div>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { updatePrivacy } from '@/api/user'
import { buildPrivacyPayload, loadPrivacyPrefs, savePrivacyPrefs } from './privacyStore'

const prefs = ref(loadPrivacyPrefs())
const saving = ref(false)
// 审核结果通知恒开（3.1.9）：渲染为置灰不可操作，而非隐藏
const auditNotify = ref(true)

async function save() {
  saving.value = true
  try {
    await updatePrivacy(buildPrivacyPayload(prefs.value))
    savePrivacyPrefs(prefs.value)
    ElMessage.success('已保存')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.detail-card {
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 20px;
  margin-top: 12px;
}

.setting-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 12px 0;
  border-bottom: 1px solid var(--border);
}

.setting-row:last-of-type {
  border-bottom: none;
}

.setting-label {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-1);
}

.setting-desc {
  margin-top: 3px;
  font-size: 12px;
  color: var(--text-3);
}

.save-btn {
  margin-top: 18px;
  width: 100%;
}
</style>
