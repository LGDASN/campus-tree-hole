<template>
  <div class="user-layout">
    <header class="top-bar">
      <router-link to="/home" class="logo tap-target">校园树洞</router-link>
      <div class="top-actions">
        <ThemeSwitcher />
        <template v-if="userStore.isLoggedIn">
          <el-dropdown @command="handleCommand">
            <span class="user-entry tap-target">{{ userStore.school || '已登录' }}</span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile">个人中心</el-dropdown-item>
                <el-dropdown-item v-if="userStore.isStaff" command="admin">管理后台</el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </template>
        <router-link v-else to="/login" class="login-entry tap-target">登录</router-link>
      </div>
    </header>
    <main class="content">
      <router-view />
    </main>
    <router-link v-if="userStore.isLoggedIn" to="/publish" class="fab tap-target" title="发布树洞">+</router-link>
  </div>
</template>

<script setup>
import { useRouter } from 'vue-router'
import { logout as logoutApi } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import ThemeSwitcher from '@/components/ThemeSwitcher.vue'

const router = useRouter()
const userStore = useUserStore()

function handleCommand(command) {
  if (command === 'profile') {
    router.push('/profile')
  } else if (command === 'admin') {
    router.push('/admin/audit')
  } else if (command === 'logout') {
    handleLogout()
  }
}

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
.user-layout {
  min-height: 100vh;
}

.top-bar {
  position: sticky;
  top: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 0 16px;
  height: 56px;
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border-bottom: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring);
}

.logo {
  font-size: 17px;
  font-weight: 700;
  letter-spacing: 1px;
  background: var(--gradient);
  -webkit-background-clip: text;
  background-clip: text;
  -webkit-text-fill-color: transparent;
  display: inline-flex;
  align-items: center;
}

.top-actions {
  display: inline-flex;
  align-items: center;
  gap: 12px;
}

.user-entry {
  color: var(--text-2);
  font-size: 14px;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  outline: none;
  transition: color 0.2s ease;
}

.user-entry:hover {
  color: var(--text-1);
}

.login-entry {
  color: var(--accent);
  font-size: 14px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
}

.fab {
  position: fixed;
  right: 20px;
  bottom: 32px;
  width: 56px;
  height: 56px;
  border-radius: 50%;
  background: var(--gradient);
  color: var(--accent-contrast);
  font-size: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: var(--shadow-fab);
  transition: transform 0.2s ease;
}

.fab:hover {
  transform: scale(1.06);
}
</style>
