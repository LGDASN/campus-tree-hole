<template>
  <div class="admin-layout">
    <aside class="admin-aside">
      <div class="admin-logo">树洞管理端</div>
      <el-menu :default-active="route.path" router class="admin-menu">
        <el-menu-item index="/admin/audit">审核队列</el-menu-item>
        <template v-if="userStore.role === 'admin'">
          <el-menu-item index="/admin/words">敏感词管理</el-menu-item>
          <el-menu-item index="/admin/users">用户管理</el-menu-item>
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

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

async function handleLogout() {
  try {
    await logoutApi()
  } catch (e) {
    // 10002/网络异常已由 request.js 统一提示；这里无论如何都要完成本地退出
  }
  userStore.clear()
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
  background: #001529;
  color: #fff;
}

.admin-logo {
  height: 52px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 600;
}

.admin-menu {
  border-right: none;
}

.admin-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.admin-top {
  height: 52px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 16px;
  background: #fff;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.06);
}

.admin-title {
  font-weight: 600;
}

.back-link {
  color: #606266;
  font-size: 13px;
  display: inline-flex;
  align-items: center;
}

.admin-content {
  flex: 1;
  padding: 16px;
  overflow: auto;
}
</style>
