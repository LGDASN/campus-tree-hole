<template>
  <div class="content">
    <!-- ⭐ 头部：像贴吧个人主页那样，把"我是谁 + 我的成绩"一次讲清 -->
    <section v-loading="loading" class="hero">
      <template v-if="me">
        <div class="hero-main">
          <div class="hero-avatar">{{ (me.school || '我')[0] }}</div>
          <div class="hero-info">
            <h2 class="hero-name">我的树洞</h2>
            <p class="hero-meta">
              {{ me.school || '未设置学校' }} · {{ roleNames[me.role] || me.role }}
              <span v-if="joinedDays !== null"> · 加入 {{ joinedDays }} 天</span>
            </p>
            <p class="hero-phone">{{ me.phone }}</p>
          </div>
          <el-button class="tap-target hero-edit" @click="router.push('/settings')">编辑资料</el-button>
        </div>

        <div class="stat-row">
          <button
            v-for="s in stats"
            :key="s.key"
            class="stat-item tap-target"
            :class="{ 'stat-active': tab === s.tab }"
            @click="switchTab(s.tab)"
          >
            <span class="stat-num">{{ s.value }}</span>
            <span class="stat-label">{{ s.label }}</span>
          </button>
        </div>

        <div v-if="me.status !== 'normal'" class="status-warning">
          <p class="status-line">{{ statusNames[me.status] }}</p>
          <p v-if="me.banUntil" class="status-line">你将于 {{ formatDateTime(me.banUntil) }} 恢复发言</p>
          <p v-if="me.banReason" class="status-line">原因：{{ me.banReason }}</p>
        </div>
      </template>

      <div v-else-if="loadFailed" class="load-failed">
        <p class="failed-text">加载失败，请检查网络后重试</p>
        <el-button class="tap-target" type="primary" @click="load">重试</el-button>
      </div>
    </section>

    <!-- Tab：帖子 / 回帖 / 点赞 / 收藏 -->
    <div class="tabs">
      <button
        v-for="t in TABS"
        :key="t.value"
        class="tab-item tap-target"
        :class="{ 'tab-active': tab === t.value }"
        @click="switchTab(t.value)"
      >
        {{ t.label }}<span class="tab-count">{{ tabCount(t.value) }}</span>
      </button>
    </div>

    <div class="profile-body">
      <div class="profile-col">
        <div v-loading="feed.loading.value" class="list">
          <div v-if="feed.error.value" class="list-failed">
            <p class="failed-text">加载失败，请检查网络后重试</p>
            <el-button class="tap-target" type="primary" @click="feed.reset()">重试</el-button>
          </div>

          <template v-else>
            <!-- 帖子 / 点赞 / 收藏：卡片与首页一致 -->
            <template v-if="tab !== 'comments'">
              <div v-for="post in feed.list.value" :key="post.postId">
                <PostCard :post="post" />
              </div>
            </template>

            <!-- 回帖：紧凑行（评论自身 + 原帖标题） -->
            <template v-else>
              <div v-for="c in feed.list.value" :key="c.commentId" class="comment-row">
                <p class="comment-text">{{ c.content }}</p>
                <div class="comment-foot">
                  <router-link
                    v-if="c.post && c.post.status === 'published'"
                    :to="`/posts/${c.post.postId}`"
                    class="comment-source"
                  >
                    {{ c.post.title || c.post.contentSnippet }}
                  </router-link>
                  <span v-else class="comment-source comment-gone">
                    {{ c.post?.title || '原帖已不可见' }}
                  </span>
                  <span class="comment-time">{{ timeAgo(c.createdAt) }}</span>
                </div>
              </div>
            </template>

            <EmptyState
              v-if="!feed.loading.value && feed.list.value.length === 0"
              :description="EMPTY_TEXT[tab]"
            />
            <div ref="sentinel" class="list-sentinel">
              {{ feed.hasMore.value ? (feed.loadingMore.value ? '加载中…' : '上滑加载更多') : feed.list.value.length ? '没有更多了' : '' }}
            </div>
          </template>
        </div>
      </div>

      <!-- 右栏：贴吧式的"资料 / 印记 / 常用功能"三张卡 -->
      <aside class="rail">
        <section class="rail-card">
          <h4 class="rail-title">我的资料</h4>
          <dl class="info-list">
            <div class="info-row"><dt>学校</dt><dd>{{ me?.school || '—' }}</dd></div>
            <div class="info-row"><dt>角色</dt><dd>{{ roleNames[me?.role] || '—' }}</dd></div>
            <div class="info-row"><dt>手机号</dt><dd>{{ me?.phone || '—' }}</dd></div>
            <div class="info-row"><dt>加入</dt><dd>{{ joinedText }}</dd></div>
          </dl>
        </section>

        <section class="rail-card">
          <h4 class="rail-title">我的印记</h4>
          <div v-if="badges.length" class="badge-list">
            <span v-for="b in badges" :key="b.label" class="badge" :title="b.desc">{{ b.label }}</span>
          </div>
          <p v-else class="rail-empty">发一条树洞，就能拿到第一枚印记</p>
        </section>

        <section class="rail-card">
          <h4 class="rail-title">常用功能</h4>
          <button class="fn-item tap-target" @click="router.push('/settings')">
            <span class="fn-dot" />隐私设置
          </button>
          <button class="fn-item tap-target" @click="router.push('/notifications')">
            <span class="fn-dot" />我的通知
          </button>
          <button class="fn-item tap-target" @click="router.push('/my-posts')">
            <span class="fn-dot" />树洞管理
          </button>
          <button class="fn-item tap-target fn-danger" @click="handleLogout">
            <span class="fn-dot" />退出登录
          </button>
        </section>
      </aside>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getUserLiked, getMe, getMyComments, getMyFavorites, getMyPosts } from '@/api/user'
import { logout as logoutApi } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import { useNotificationStore } from '@/stores/notification'
import { useCursorList } from '@/composables/useCursorList'
import { formatDateTime } from '@/utils/datetime'
import { timeAgo } from '@/utils/timeAgo'
import PostCard from '@/components/PostCard.vue'
import EmptyState from '@/components/EmptyState.vue'

const router = useRouter()
const userStore = useUserStore()
const notificationStore = useNotificationStore()

const roleNames = { user: '学生', auditor: '审核员', admin: '管理员' }
const statusNames = { muted: '已被禁言', limited: '已被限流', banned: '已被封禁' }

const TABS = [
  { value: 'posts', label: '帖子' },
  { value: 'comments', label: '回帖' },
  { value: 'liked', label: '点赞' },
  { value: 'favorites', label: '收藏' },
]

const EMPTY_TEXT = {
  posts: '还没有发布过树洞',
  comments: '还没有评论过别人的树洞',
  liked: '还没有点过赞',
  favorites: '还没有收藏',
}

const me = ref(null)
const loading = ref(true)
const loadFailed = ref(false)
const tab = ref('posts')
const sentinel = ref(null)
let observer = null

/** 四个 Tab 各自对应一个接口；游标列表在切换 Tab 时 reset（分页状态不能跨列表复用） */
const fetcher = ({ cursor, size }) => {
  const params = { cursor, size }
  if (tab.value === 'comments') return getMyComments(params)
  if (tab.value === 'liked') return getUserLiked(params)
  if (tab.value === 'favorites') return getMyFavorites(params)
  return getMyPosts(params)
}
const feed = useCursorList(fetcher, { size: 10 })

const joinedDays = computed(() => {
  if (!me.value?.joinedAt) return null
  const ms = Date.now() - new Date(me.value.joinedAt).getTime()
  return Math.max(1, Math.floor(ms / 86400000))
})

const joinedText = computed(() => {
  if (!me.value?.joinedAt) return '—'
  const d = new Date(me.value.joinedAt)
  const text = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
  return joinedDays.value === null ? text : `${text}（${joinedDays.value} 天）`
})

const stats = computed(() => [
  { key: 'likeReceived', label: '获赞', value: me.value?.likeReceived ?? 0, tab: 'posts' },
  { key: 'postCount', label: '发帖', value: me.value?.postCount ?? 0, tab: 'posts' },
  { key: 'commentCount', label: '评论', value: me.value?.commentCount ?? 0, tab: 'comments' },
  { key: 'likedCount', label: '点赞', value: me.value?.likedCount ?? 0, tab: 'liked' },
])

/** ⭐ 印记由已有统计推导，不额外存表：少一张表、少一处不一致 */
const badges = computed(() => {
  const m = me.value
  if (!m) return []
  const list = []
  if ((m.postCount ?? 0) >= 1) list.push({ label: '初次发声', desc: '发布了第一条树洞' })
  if ((m.postCount ?? 0) >= 10) list.push({ label: '树洞常客', desc: '累计发布 10 条' })
  if ((m.likeReceived ?? 0) >= 10) list.push({ label: '被看见', desc: '累计收到 10 个赞' })
  if ((m.likeReceived ?? 0) >= 100) list.push({ label: '人气作者', desc: '累计收到 100 个赞' })
  if ((m.commentCount ?? 0) >= 10) list.push({ label: '热心同学', desc: '累计评论 10 条' })
  return list
})

function tabCount(value) {
  const m = me.value
  if (!m) return ''
  if (value === 'posts') return m.postCount ?? 0
  if (value === 'comments') return m.commentCount ?? 0
  if (value === 'liked') return m.likedCount ?? 0
  return m.favoriteCount ?? 0
}

async function switchTab(value) {
  if (tab.value === value) return
  tab.value = value
  await feed.reset()
}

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

async function handleLogout() {
  try {
    await logoutApi()
  } catch {
    // 无论后端是否成功，本地必须完成退出（否则用户卡在"看似已退出"的状态）
  }
  userStore.clear()
  notificationStore.clear()
  ElMessage.success('已退出登录')
  router.replace('/login')
}

onMounted(async () => {
  await load()
  await feed.reset()
  observer = new IntersectionObserver(
    (entries) => {
      if (entries[0].isIntersecting) feed.loadMore()
    },
    { rootMargin: '200px' },
  )
  if (sentinel.value) observer.observe(sentinel.value)
})

onBeforeUnmount(() => observer?.disconnect())
</script>

<style scoped>
/* ===== 头部（贴吧式：横幅 + 大头像 + 统计） ===== */
.hero {
  background: linear-gradient(135deg, color-mix(in srgb, var(--accent) 16%, transparent), transparent 65%);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: 18px 20px;
  min-height: 120px;
}

.hero-main {
  display: flex;
  align-items: center;
  gap: 14px;
}

.hero-avatar {
  width: 64px;
  height: 64px;
  flex: none;
  border-radius: 50%;
  background: var(--gradient);
  color: var(--accent-contrast, #fff);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 26px;
  font-weight: 700;
}

.hero-info {
  min-width: 0;
  flex: 1;
}

.hero-name {
  margin: 0;
  font-size: 20px;
  font-weight: 700;
  color: var(--text-1);
}

.hero-meta {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--text-2);
}

.hero-phone {
  margin: 2px 0 0;
  font-size: 12px;
  color: var(--text-3);
}

.hero-edit {
  flex: none;
}

.stat-row {
  display: flex;
  gap: 6px;
  margin-top: 16px;
}

.stat-item {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  padding: 8px 0;
  background: transparent;
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease;
}

.stat-item:hover,
.stat-active {
  background: color-mix(in srgb, var(--accent) 10%, transparent);
  border-color: color-mix(in srgb, var(--accent) 30%, transparent);
}

.stat-num {
  font-size: 20px;
  font-weight: 700;
  color: var(--text-1);
}

.stat-label {
  font-size: 12px;
  color: var(--text-2);
}

.status-warning {
  margin-top: 14px;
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

/* ===== 标签页 ===== */
.tabs {
  display: flex;
  gap: 18px;
  margin: 16px 0 12px;
  border-bottom: 1px solid var(--border);
  padding: 0 4px;
}

.tab-item {
  position: relative;
  padding: 8px 2px 10px;
  background: none;
  border: none;
  font-size: 14px;
  color: var(--text-2);
  cursor: pointer;
}

.tab-active {
  color: var(--text-1);
  font-weight: 600;
}

.tab-active::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -1px;
  height: 2px;
  border-radius: 2px;
  background: var(--accent);
}

.tab-count {
  margin-left: 4px;
  font-size: 11px;
  color: var(--text-3);
}

/* ===== 两列：列表 + 右栏 ===== */
.profile-body {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 290px;
  gap: 20px;
  align-items: start;
}

.profile-col {
  min-width: 0;
}

.rail {
  position: sticky;
  top: 12px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.rail-card {
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 14px;
}

.rail-title {
  margin: 0 0 10px;
  font-size: 13px;
  font-weight: 600;
  color: var(--text-3);
  letter-spacing: 1px;
}

.rail-empty {
  margin: 0;
  font-size: 12px;
  color: var(--text-3);
}

.info-list {
  margin: 0;
}

.info-row {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  padding: 4px 0;
  font-size: 13px;
}

.info-row dt {
  color: var(--text-3);
}

.info-row dd {
  margin: 0;
  color: var(--text-1);
  word-break: break-all;
  text-align: right;
}

.badge-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.badge {
  padding: 4px 10px;
  font-size: 12px;
  color: var(--accent);
  background: color-mix(in srgb, var(--accent) 12%, transparent);
  border-radius: 999px;
}

.fn-item {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 8px 6px;
  background: none;
  border: none;
  border-radius: var(--radius-md);
  font-size: 13px;
  color: var(--text-1);
  text-align: left;
  cursor: pointer;
}

.fn-item:hover {
  background: var(--tag-bg);
}

.fn-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--accent);
}

.fn-danger {
  color: var(--danger, #e5484d);
}

.fn-danger .fn-dot {
  background: var(--danger, #e5484d);
}

/* ===== 回帖行 ===== */
.comment-row {
  padding: 12px 14px;
  margin-bottom: 10px;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
}

.comment-text {
  margin: 0;
  font-size: 14px;
  line-height: 1.6;
  color: var(--text-1);
  word-break: break-word;
}

.comment-foot {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 8px;
  font-size: 12px;
}

.comment-source {
  color: var(--text-2);
  text-decoration: none;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.comment-source:hover {
  color: var(--accent);
}

.comment-gone {
  color: var(--text-3);
}

.comment-time {
  margin-left: auto;
  color: var(--text-3);
}

.blocked-hint {
  margin-bottom: 6px;
  padding: 6px 10px;
  font-size: 12px;
  border-radius: var(--radius-md);
  background: color-mix(in srgb, var(--danger, #e5484d) 10%, transparent);
  color: var(--text-1);
}

.list-failed,
.load-failed {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  padding: 32px 0;
}

.failed-text {
  color: var(--text-3);
  font-size: 13px;
}

.list-sentinel {
  text-align: center;
  color: var(--text-3);
  font-size: 12px;
  padding: 10px 0 4px;
}

@media (max-width: 1100px) {
  .profile-body {
    grid-template-columns: minmax(0, 1fr);
  }

  .rail {
    position: static;
  }
}
</style>
