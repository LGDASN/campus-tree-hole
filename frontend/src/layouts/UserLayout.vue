<template>
  <div class="user-layout">
    <header class="top-bar">
      <router-link to="/home" class="logo tap-target">校园树洞</router-link>
      <div class="top-actions">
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
  padding: 0 16px;
  height: 52px;
  background: #fff;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.06);
}

.logo {
  font-size: 17px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
}

.user-entry {
  color: #606266;
  font-size: 14px;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  outline: none;
}

.login-entry {
  color: #409eff;
  font-size: 14px;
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
  background: #409eff;
  color: #fff;
  font-size: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 4px 12px rgba(64, 158, 255, 0.4);
}
</style>
