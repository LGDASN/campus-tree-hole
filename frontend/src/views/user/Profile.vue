<template>
  <div class="content">
    <h3 class="page-title">个人中心</h3>

    <div v-loading="loading" class="detail-card">
      <template v-if="me">
        <div class="profile-head">
          <div class="profile-avatar">同</div>
          <div class="profile-info">
            <div class="profile-name">同学 {{ me.phone }}</div>
            <!-- 手机号为后端脱敏值（3.1.4：MaskUtil 统一脱敏），前端不做二次处理 -->
            <div class="profile-meta">{{ me.school }} · {{ roleNames[me.role] }}</div>
          </div>
        </div>

        <div v-if="me.status !== 'normal'" class="status-warning">
          <p class="status-line">{{ statusNames[me.status] }}</p>
          <p v-if="me.banUntil" class="status-line">你将于 {{ formatDateTime(me.banUntil) }} 恢复发言</p>
          <p v-if="me.banReason" class="status-line">原因：{{ me.banReason }}</p>
        </div>

        <div class="count-row">
          <router-link to="/my-posts" class="count-card">
            <div class="count-num">{{ me.postCount }}</div>
            <div class="count-label">我的树洞</div>
          </router-link>
          <router-link to="/my-comments" class="count-card">
            <div class="count-num">{{ me.commentCount }}</div>
            <div class="count-label">我的评论</div>
          </router-link>
          <router-link to="/my-favorites" class="count-card">
            <div class="count-num">{{ me.favoriteCount }}</div>
            <div class="count-label">我的收藏</div>
          </router-link>
        </div>
      </template>

      <div v-else-if="loadFailed" class="load-failed">
        <p class="failed-text">加载失败，请检查网络后重试</p>
        <el-button class="tap-target" type="primary" @click="load">重试</el-button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { getMe } from '@/api/user'
import { formatDateTime } from '@/utils/datetime'

const me = ref(null)
const loading = ref(true)
const loadFailed = ref(false)

const roleNames = { user: '学生', auditor: '审核员', admin: '管理员' }
const statusNames = { muted: '已被禁言', limited: '已被限流', banned: '已被封禁' }

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    me.value = await getMe()
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

onMounted(load)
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
  min-height: 200px;
}

.profile-head {
  display: flex;
  align-items: center;
  gap: 14px;
}

.profile-avatar {
  width: 56px;
  height: 56px;
  border-radius: var(--radius-lg);
  background: var(--gradient);
  color: var(--accent-contrast, #fff);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 20px;
  font-weight: 700;
}

.profile-name {
  font-size: 17px;
  font-weight: 600;
  color: var(--text-1);
}

.profile-meta {
  margin-top: 4px;
  font-size: 13px;
  color: var(--text-2);
}

.status-warning {
  margin-top: 16px;
  padding: 10px 14px;
  border-radius: var(--radius-md);
  background: color-mix(in srgb, var(--accent) 10%, transparent);
  border: 1px solid color-mix(in srgb, var(--accent) 30%, transparent);
}

.status-line {
  margin: 2px 0;
  font-size: 13px;
  color: var(--text-1);
}

.count-row {
  display: flex;
  gap: 10px;
  margin-top: 18px;
}

.count-card {
  flex: 1;
  text-align: center;
  padding: 14px 0;
  border-radius: var(--radius-md);
  background: var(--tag-bg);
  text-decoration: none;
  transition: transform 0.15s ease;
}

.count-card:hover {
  transform: translateY(-2px);
}

.count-num {
  font-size: 22px;
  font-weight: 700;
  color: var(--text-1);
}

.count-label {
  margin-top: 4px;
  font-size: 12px;
  color: var(--text-2);
}

.load-failed {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  padding-top: 40px;
}

.failed-text {
  color: var(--text-3);
  font-size: 13px;
}
</style>
