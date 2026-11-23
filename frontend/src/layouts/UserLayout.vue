<template>
  <div class="user-layout">
    <header class="top-bar">
      <div class="top-left">
        <router-link to="/home" class="logo tap-target">校园树洞</router-link>
      </div>
      <div class="top-search">
        <el-input
          v-model="searchText"
          placeholder="搜索树洞，回车搜索"
          clearable
          class="search-input"
          @keyup.enter="doSearch"
        >
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
      </div>
      <div class="top-right">
        <ThemeSwitcher />
        <template v-if="userStore.isLoggedIn">
          <router-link to="/notifications" class="bell tap-target" title="通知">
            <el-badge :value="notificationStore.unreadCount" :hidden="notificationStore.unreadCount === 0" :max="99">
              <el-icon :size="18"><Bell /></el-icon>
            </el-badge>
          </router-link>
          <button class="avatar tap-target" type="button" title="我的" @click="router.push('/profile')">
            {{ avatarChar }}
          </button>
          <el-dropdown trigger="click" @command="handleCommand">
            <button class="more-btn tap-target" type="button" title="更多">
              <el-icon :size="16"><MoreFilled /></el-icon>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile">我的</el-dropdown-item>
                <el-dropdown-item v-if="userStore.isStaff" command="admin">管理后台</el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </template>
        <router-link v-else to="/login" class="login-entry tap-target">登录</router-link>
      </div>
    </header>

    <div class="layout-body">
      <aside class="side-bar">
        <nav class="side-nav">
          <router-link
            to="/home"
            class="nav-item tap-target"
            :class="{ active: route.path === '/home' }"
          >
            <el-icon :size="17"><HomeFilled /></el-icon>
            <span>首页</span>
          </router-link>
          <router-link
            to="/profile"
            class="nav-item tap-target"
            :class="{ active: route.path === '/profile' }"
          >
            <el-icon :size="17"><User /></el-icon>
            <span>我的</span>
          </router-link>
          <router-link
            to="/settings"
            class="nav-item tap-target"
            :class="{ active: route.path === '/settings' }"
          >
            <el-icon :size="17"><Setting /></el-icon>
            <span>隐私设置</span>
          </router-link>
        </nav>
        <div class="side-divider"></div>
        <div class="freq-section">
          <h4 class="freq-title">常逛的帖子</h4>
          <ul v-if="recentPosts.length" class="freq-list">
            <li v-for="p in recentPosts" :key="p.postId">
              <router-link :to="`/posts/${p.postId}`" class="freq-item" :title="p.contentSnippet">
                <span class="freq-snippet">{{ p.title || p.contentSnippet }}</span>
                <span class="freq-meta">{{ p.displayName }} · 去过 {{ p.viewCount }} 次</span>
              </router-link>
            </li>
          </ul>
          <p v-else-if="!userStore.isLoggedIn" class="freq-empty">登录后，你常逛的帖子会出现在这里</p>
          <p v-else-if="recentLoading" class="freq-empty">加载中…</p>
          <p v-else class="freq-empty">你还没有常逛的帖子</p>
        </div>
      </aside>

      <main class="main-pane">
        <router-view />
      </main>
    </div>

    <router-link v-if="userStore.isLoggedIn" to="/publish" class="fab tap-target" title="发布树洞">+</router-link>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { HomeFilled, User, Search, MoreFilled, Setting, Bell } from '@element-plus/icons-vue'
import { logout as logoutApi } from '@/api/auth'
import { getRecentPosts } from '@/api/user'
import { useUserStore } from '@/stores/user'
import { useNotificationStore } from '@/stores/notification'
import ThemeSwitcher from '@/components/ThemeSwitcher.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const notificationStore = useNotificationStore()

// 登录后拉取未读数(契约 3.7.2:轻量接口,角标用);路由切换时校准
// 阶段六 minor ③:守卫随组件注册/注销,防钩子累加
let offAfterEach = null

// 常逛的帖子(契约 3.1.10):浏览记录由详情页服务端写入,这里只读。
// 路由切换后刷新一次 —— 用户刚从详情页回来,榜单应该已经更新。
const recentPosts = ref([])
const recentLoading = ref(false)

async function loadRecentPosts() {
  if (!userStore.isLoggedIn) {
    recentPosts.value = []
    return
  }
  recentLoading.value = true
  try {
    recentPosts.value = await getRecentPosts({ size: 5 })
  } catch {
    // request 层已统一提示;侧栏小部件失败不该打扰用户,静默降级为空
    recentPosts.value = []
  } finally {
    recentLoading.value = false
  }
}

onMounted(() => {
  if (userStore.isLoggedIn) notificationStore.fetchUnread()
  loadRecentPosts()
  offAfterEach = router.afterEach(() => {
    if (userStore.isLoggedIn) notificationStore.fetchUnread()
    loadRecentPosts()
  })
})
onBeforeUnmount(() => offAfterEach?.())

const avatarChar = computed(() => (userStore.school || '我').slice(0, 1))

// 顶栏搜索(契约 3.4.6):回车后跳首页搜索模式
const searchText = ref('')
function doSearch() {
  const kw = searchText.value.trim()
  if (!kw) return
  router.push({ path: '/home', query: { keyword: kw } })
}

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
  notificationStore.clear() // 阶段六 minor ④:清角标,防下一账号看到残留未读数
  router.replace('/login')
}
</script>

<style scoped>
.user-layout {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
}

/* ===== 顶栏：左侧 logo + 70% 居中搜索 + 右侧头像/更多 ===== */
.top-bar {
  position: sticky;
  top: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 0 20px;
  height: 60px;
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border-bottom: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring);
}

.top-left {
  flex: 1 1 0;
  min-width: 0;
  display: flex;
  align-items: center;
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

/* 搜索栏：占整个横向的 70%，两侧均分剩余空间即居中 */
.top-search {
  flex: 0 0 70%;
}

.search-input :deep(.el-input__wrapper) {
  background: var(--surface);
  box-shadow: 0 0 0 1px var(--border) inset;
  border-radius: 999px;
}

.top-right {
  flex: 1 1 0;
  min-width: 0;
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 12px;
}

.avatar {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  border: none;
  cursor: pointer;
  background: var(--gradient);
  color: var(--accent-contrast);
  font-weight: 600;
  font-size: 14px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: transform 0.2s ease;
}

.avatar:hover {
  transform: scale(1.08);
}

.more-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--border);
  border-radius: 50%;
  background: var(--surface);
  color: var(--text-2);
  cursor: pointer;
  transition: color 0.2s ease, background-color 0.2s ease;
}

.bell {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--text-2);
  transition: color 0.2s ease;
}

.bell:hover {
  color: var(--accent);
}

.more-btn:hover {
  color: var(--accent);
}

.login-entry {
  color: var(--accent);
  font-size: 14px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
}

/* ===== 主体：左 30% 小栏 + 右 70% 内容区 ===== */
.layout-body {
  flex: 1;
  display: flex;
  min-height: calc(100vh - 60px);
}

.side-bar {
  flex: 0 0 30%;
  max-width: 360px;
  min-width: 240px;
  display: flex;
  flex-direction: column;
  padding: 20px 14px;
  border-right: 1px solid var(--border);
  background: var(--surface-solid);
}

.side-nav {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.nav-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 14px;
  border-radius: var(--radius-md);
  color: var(--text-2);
  font-size: 15px;
  transition: background-color 0.2s ease, color 0.2s ease;
}

.nav-item:hover {
  color: var(--text-1);
  background: var(--tag-bg);
}

.nav-item.active {
  color: var(--accent);
  background: var(--tag-bg);
  font-weight: 600;
}

.side-divider {
  border-top: 1px solid var(--border);
  margin: 14px 10px;
}

.freq-title {
  margin: 0 0 8px;
  padding: 0 14px;
  font-size: 13px;
  font-weight: 600;
  color: var(--text-3);
  letter-spacing: 1px;
}

.freq-empty {
  padding: 0 14px;
  font-size: 13px;
  color: var(--text-3);
}

/* 常逛的帖子（契约 3.1.10：按浏览次数倒序，已由后端过滤不可见内容） */
.freq-list {
  list-style: none;
  margin: 0;
  padding: 0 8px;
}

.freq-item {
  display: block;
  padding: 7px 6px;
  border-radius: var(--radius-md);
  text-decoration: none;
  transition: background-color 0.15s ease;
}

.freq-item:hover {
  background: var(--tag-bg);
}

.freq-snippet {
  display: block;
  font-size: 13px;
  color: var(--text-2);
  line-height: 1.45;
  /* 两行截断：侧栏很窄，长摘要会把导航挤下去 */
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-word;
}

.freq-meta {
  display: block;
  margin-top: 3px;
  font-size: 11px;
  color: var(--text-3);
}

.main-pane {
  flex: 1;
  min-width: 0;
}

/* 右 70% 内容区：内容页的 .content 撑满面板、去掉 640px 居中约束 */
.main-pane :deep(.content) {
  max-width: none;
  padding: 20px 28px 96px;
}

/* ===== 悬浮发布按钮 ===== */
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
  z-index: 9;
}

.fab:hover {
  transform: scale(1.06);
}

/* ===== 移动端回退（NFR-U-002）：≤900px 时搜索占满、侧栏变顶部导航条 ===== */
@media (max-width: 900px) {
  .top-bar {
    gap: 10px;
    padding: 0 12px;
  }

  .top-left {
    display: none;
  }

  .top-search {
    flex: 1 1 auto;
  }

  .layout-body {
    flex-direction: column;
  }

  .side-bar {
    flex: none;
    width: 100%;
    max-width: none;
    min-width: 0;
    flex-direction: row;
    align-items: center;
    padding: 6px 12px;
    border-right: none;
    border-bottom: 1px solid var(--border);
  }

  .side-nav {
    flex-direction: row;
    gap: 8px;
  }

  .side-divider,
  .freq-section {
    display: none;
  }

  .main-pane :deep(.content) {
    padding: 12px 12px 96px;
  }
}
</style>
