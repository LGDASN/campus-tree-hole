<template>
  <div class="admin-layout">
    <aside class="admin-aside">
      <div class="admin-logo">树洞管理端</div>
      <el-menu :default-active="route.path" router class="admin-menu">
        <el-menu-item index="/admin/audit">审核队列</el-menu-item>
        <el-menu-item index="/admin/ai-labels">AI 识别结果</el-menu-item>
        <template v-if="userStore.role === 'admin'">
          <el-menu-item index="/admin/words">敏感词管理</el-menu-item>
          <el-menu-item index="/admin/users">用户管理</el-menu-item>
          <el-menu-item index="/admin/schools">学校管理</el-menu-item>
          <el-menu-item index="/admin/logs">操作日志</el-menu-item>
          <el-menu-item index="/admin/ai">AI 配置</el-menu-item>
          <el-menu-item index="/admin/params">参数配置</el-menu-item>
        </template>
      </el-menu>
    </aside>
    <div class="admin-main">
      <header class="admin-top">
        <span class="admin-title">{{ route.meta.title }}</span>
        <div class="admin-actions">
          <ThemeSwitcher />
          <router-link to="/home" class="back-link tap-target">返回用户端</router-link>
          <el-button text @click="handleLogout">退出登录</el-button>
        </div>
      </header>
      <main class="admin-content">
        <router-view />
      </main>
    </div>
  </div>
</template>

<script setup>
import { useRoute, useRouter } from 'vue-router'
import { logout as logoutApi } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import { useNotificationStore } from '@/stores/notification'
import ThemeSwitcher from '@/components/ThemeSwitcher.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const notificationStore = useNotificationStore()

async function handleLogout() {
  try {
    await logoutApi()
  } catch (e) {
    // 10002/网络异常已由 request.js 统一提示；这里无论如何都要完成本地退出
  }
  userStore.clear()
  notificationStore.clear() // 阶段六 minor ④:清角标,防下一账号看到残留未读数
  router.replace('/login')
}
</script>

<style scoped>
.admin-layout {
  display: flex;
  min-height: 100vh;
}

.admin-aside {
  width: 200px;
  flex-shrink: 0;
  background: var(--surface-solid);
  border-right: 1px solid var(--border);
  transition: background-color 0.3s ease;
}

.admin-logo {
  height: 56px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  letter-spacing: 1px;
  background: var(--gradient);
  -webkit-background-clip: text;
  background-clip: text;
  -webkit-text-fill-color: transparent;
}

.admin-menu {
  border-right: none;
  /* el-menu 用令牌接管（覆盖 EP 默认/深色变量） */
  --el-menu-bg-color: transparent;
  --el-menu-text-color: var(--text-2);
  --el-menu-hover-bg-color: var(--tag-bg);
  --el-menu-hover-text-color: var(--text-1);
  --el-menu-active-color: var(--accent);
  --el-menu-item-height: 46px;
}

.admin-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.admin-top {
  height: 56px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 0 16px;
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border-bottom: 1px solid var(--border);
}

.admin-title {
  font-weight: 600;
  color: var(--text-1);
}

.admin-actions {
  display: inline-flex;
  align-items: center;
  gap: 12px;
}

.back-link {
  color: var(--text-2);
  font-size: 13px;
  display: inline-flex;
  align-items: center;
  transition: color 0.2s ease;
}

.back-link:hover {
  color: var(--accent);
}

.admin-content {
  flex: 1;
  padding: 20px 24px;
  overflow: auto;
}

/* ===== 移动端回退(阶段六 2.2,NFR-U-002):≤900px 侧栏折叠为顶部横向菜单条 =====
   固定 200px 侧栏在 375px 下只剩 175px 内容区,表格不可用;照 UserLayout 同款思路 */
@media (max-width: 900px) {
  .admin-layout {
    flex-direction: column;
  }

  .admin-aside {
    width: 100%;
    border-right: none;
    border-bottom: 1px solid var(--border);
  }

  .admin-menu {
    display: flex;
    overflow-x: auto;
  }

  .admin-content {
    padding: 12px;
  }
}
</style>
