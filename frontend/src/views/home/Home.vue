<template>
  <div class="content">
    <div class="home-body">
      <div class="feed-col">
        <div v-if="!keyword" class="tag-row">
          <!-- ⭐ "全部"：显式的"不带任何标签筛选"入口 -->
          <el-tag
            :class="{ 'tag-active': activeTag === '' }"
            round
            class="tap-target tag-item"
            @click="activeTag = ''"
          >
            全部
          </el-tag>
          <!-- ⭐ "未标注"：只有确实存在无标签帖子时才出现（否则点进去是空的） -->
          <el-tag
            v-if="hasUntagged"
            :class="{ 'tag-active': activeTag === 'none' }"
            round
            class="tap-target tag-item"
            @click="activeTag = activeTag === 'none' ? '' : 'none'"
          >
            未标注
          </el-tag>
          <el-tag
            v-for="tag in taggedEmotions"
            :key="tag.value"
            :class="{ 'tag-active': activeTag === tag.value }"
            round
            class="tap-target tag-item"
            @click="activeTag = activeTag === tag.value ? '' : tag.value"
          >
            {{ tag.label }}
          </el-tag>
        </div>

        <div v-if="keyword" class="search-hint">「{{ keyword }}」的搜索结果</div>

        <div v-loading="feed.loading.value" class="feed">
          <div v-if="feed.error.value" class="feed-failed">
            <p class="failed-text">加载失败，请检查网络后重试</p>
            <el-button class="tap-target" type="primary" @click="feed.reset()">重试</el-button>
          </div>

          <template v-else>
            <PostCard v-for="post in feed.list.value" :key="post.postId" :post="post" />
            <!-- 游客未选学校:给出明确的重新打开入口(评审 Important #3) -->
            <EmptyState
              v-if="!feed.loading.value && !feed.error.value && feed.list.value.length === 0 && !school"
              title="请先选择学校"
              description="游客浏览需先选择学校，才能看到本校树洞"
              action-text="选择学校"
              @action="openSchoolPicker"
            />
            <EmptyState
              v-else-if="!feed.loading.value && feed.list.value.length === 0"
              title="这里还空空的"
              :description="keyword ? '没有找到相关树洞' : '还没有树洞，来发第一条吧'"
            />
            <div ref="sentinel" class="feed-sentinel">
              {{ feed.hasMore.value ? (feed.loadingMore.value ? '加载中…' : '上滑加载更多') : feed.list.value.length ? '没有更多了' : '' }}
            </div>
          </template>
        </div>
      </div>

      <!-- 右栏：热门帖子 + 热门话题（贴吧式，窄屏隐藏） -->
      <aside v-if="!keyword" class="rail">
        <section class="rail-card">
          <h4 class="rail-title">热门帖子</h4>
          <ol v-if="hotPosts.length" class="hot-list">
            <li v-for="(p, i) in hotPosts" :key="p.postId">
              <router-link :to="`/posts/${p.postId}`" class="hot-item">
                <span class="hot-rank" :class="{ 'hot-rank-top': i < 3 }">{{ i + 1 }}</span>
                <span class="hot-body">
                  <span class="hot-snippet">{{ p.title || p.contentSnippet }}</span>
                  <span class="hot-meta">{{ p.displayName }} · 赞 {{ p.likeCount }} · 评 {{ p.commentCount }}</span>
                </span>
              </router-link>
            </li>
          </ol>
          <p v-else class="rail-empty">最近还没有热门内容</p>
        </section>

        <!-- ⭐ 话题卡 flex:1：背景向下铺开，与左列视觉齐平 -->
        <section class="rail-card rail-topics">
          <h4 class="rail-title">热门话题</h4>
          <div v-if="topics.length" class="topic-list">
            <button
              v-for="t in topics"
              :key="t.tag"
              class="topic-chip tap-target"
              :class="{ 'topic-active': activeTag === t.emotionTag, 'topic-static': !t.emotionTag }"
              :disabled="!t.emotionTag"
              :title="t.emotionTag ? `筛选：${t.label}` : '纯展示话题（未绑定标签，不可筛选）'"
              @click="onTopicClick(t)"
            >
              {{ t.label }}<span class="topic-count">{{ t.count }}</span>
            </button>
          </div>
          <p v-else class="rail-empty">最近还没有话题</p>
        </section>
      </aside>
    </div>

    <!-- 游客学校选择(契约 3.4.4:未登录时列表必须传 school)。
         不可通过 ESC/X 关闭 —— 未选学校时首页无处可去,只能选完开始浏览 -->
    <el-dialog
      v-model="schoolPickerVisible"
      title="选择你的学校"
      width="340px"
      :close-on-click-modal="false"
      :close-on-press-escape="false"
      :show-close="false"
    >
      <p class="school-tip">游客浏览需先选择学校，仅展示本校内容</p>
      <el-select v-model="pickedSchoolId" placeholder="选择学校" style="width: 100%" :loading="schoolsLoading">
        <el-option v-for="s in schools" :key="s.id" :value="s.id" :label="s.name" />
      </el-select>
      <p v-if="!schoolsLoading && schools.length === 0" class="school-tip">学校列表加载失败</p>
      <template #footer>
        <el-button v-if="!schoolsLoading && schools.length === 0" @click="openSchoolPicker">重新加载</el-button>
        <el-button type="primary" :disabled="!pickedSchoolId" @click="confirmSchool">开始浏览</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { getHotPosts, getPosts, getTopics, searchPosts } from '@/api/post'
import { getSchools } from '@/api/school'
import { useUserStore } from '@/stores/user'
import { useCursorList } from '@/composables/useCursorList'
import { getGuestSchool, saveGuestSchool } from '@/utils/guestSchool'
import PostCard from '@/components/PostCard.vue'
import EmptyState from '@/components/EmptyState.vue'
import { emotionTags } from '@/stores/dict'

const route = useRoute()
const userStore = useUserStore()

const activeTag = ref('')
const keyword = computed(() => (route.query.keyword || '').trim())

// —— 学校(3.4.4:游客必须传 school,登录用户取账号学校) ——
const school = computed(() => userStore.school || getGuestSchool() || '')
const schoolPickerVisible = ref(false)
const schools = ref([])
const pickedSchoolId = ref(null)

const fetcher = ({ cursor, size }) => {
  const params = { school: school.value, emotionTag: activeTag.value || undefined, cursor, size }
  return keyword.value ? searchPosts({ ...params, keyword: keyword.value }) : getPosts(params)
}
const feed = useCursorList(fetcher, { size: 10 })

const sentinel = ref(null)
let observer = null

// —— 右栏（热门帖子 3.4.7 / 热门话题 3.4.8）与"未标注"入口的可见性 ——
const hotPosts = ref([])
const topics = ref([])
// "未标注"胶囊只在确实有无标签帖子时出现（后端 none 过滤本就支持，见 3.4.4）
const hasUntagged = ref(false)
const taggedEmotions = computed(() => emotionTags.filter((t) => t.value !== 'none'))

/**
 * 点话题胶囊 → 按话题绑定的情绪标签筛选。
 *
 * ⭐ 用 `emotionTag` 而不是 `tag`：`tag` 是话题编码（运营可自定义），
 * 帖子只认情绪标签；纯展示话题（无绑定标签）不可点。
 */
function onTopicClick(t) {
  if (!t.emotionTag) return
  activeTag.value = activeTag.value === t.emotionTag ? '' : t.emotionTag
}
async function loadRail() {
  if (!school.value) return
  // 三件事互不依赖，并发取；右栏失败只静默降级 —— 小部件不该打扰用户
  const [hot, topic, noneProbe] = await Promise.allSettled([
    getHotPosts({ school: school.value, size: 5 }),
    getTopics({ school: school.value, size: 6 }),
    getPosts({ school: school.value, emotionTag: 'none', size: 1 }),
  ])
  hotPosts.value = hot.status === 'fulfilled' ? hot.value || [] : []
  topics.value = topic.status === 'fulfilled' ? topic.value || [] : []
  hasUntagged.value = noneProbe.status === 'fulfilled' && (noneProbe.value?.length ?? 0) > 0
  // 若"未标注"消失了但当前正筛着它，回到"全部"，避免出现空列表却看不出原因
  if (!hasUntagged.value && activeTag.value === 'none') activeTag.value = ''
}

const schoolsLoading = ref(false)

async function openSchoolPicker() {
  schoolPickerVisible.value = true
  schoolsLoading.value = true
  try {
    schools.value = await getSchools()
  } catch {
    // request 层已 toast;保持弹窗打开,提供「重新加载」
    schools.value = []
  } finally {
    schoolsLoading.value = false
  }
}

async function ensureSchool() {
  if (school.value) return true
  await openSchoolPicker()
  return false
}

async function confirmSchool() {
  const s = schools.value.find((x) => x.id === pickedSchoolId.value)
  if (!s) return
  saveGuestSchool(s.name)
  schoolPickerVisible.value = false
  await feed.reset()
  await loadRail()
}

onMounted(async () => {
  if (await ensureSchool()) {
    await feed.reset()
    await loadRail()
  }
  observer = new IntersectionObserver(
    (entries) => {
      if (entries[0].isIntersecting) feed.loadMore()
    },
    { rootMargin: '200px' },
  )
  if (sentinel.value) observer.observe(sentinel.value)
  // ⭐ 处置可能发生在别的窗口/账号（管理员屏蔽、AI 自动处置）：回到本页时静默刷新第一页，
  //    避免"已经屏蔽了，但用户端列表还停在旧快照里" —— 这会被误解为"屏蔽无效"。
  document.addEventListener('visibilitychange', onPageVisible)
})

function onPageVisible() {
  if (document.visibilityState === 'visible') {
    feed.reset()
    loadRail()
  }
}

onBeforeUnmount(() => {
  observer?.disconnect()
  document.removeEventListener('visibilitychange', onPageVisible)
})

watch(keyword, async () => {
  // 搜索接口（3.4.6）只接受 keyword/school/cursor/size，不支持按情绪标签过滤；
  // 进入搜索态时清空已选标签，避免"标签仍高亮但筛选不生效"的错觉。
  if (keyword.value) activeTag.value = ''
  await feed.reset()
})
watch(activeTag, async () => { await feed.reset() })
</script>

<style scoped>
/* 贴吧式三栏：中间核心内容 + 右侧热门/话题。
   窄屏（<1200px）隐藏右栏 —— 右栏是"加分项"，不能挤掉正文 */
.home-body {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 300px;
  gap: 24px;
  align-items: start;
}

.feed-col {
  min-width: 0;
  width: 100%;
  max-width: 760px;
  margin: 0 auto;
}

.rail {
  position: sticky;
  top: 12px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  /* ⭐ 给右栏一个最小高度：话题卡才能"向下铺开"背景，而不是缩成一小块 */
  min-height: calc(100vh - 200px);
}

/* ⭐ 话题卡吃掉右栏的剩余高度 —— 视觉上背景一路铺到页面底部 */
.rail-topics {
  flex: 1;
  min-height: 220px;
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
  font-size: 13px;
  color: var(--text-3);
}

.hot-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.hot-item {
  display: flex;
  gap: 8px;
  padding: 6px 4px;
  border-radius: var(--radius-md);
  text-decoration: none;
}

.hot-item:hover {
  background: var(--tag-bg);
}

.hot-rank {
  flex: none;
  width: 16px;
  font-size: 12px;
  font-weight: 600;
  color: var(--text-3);
  line-height: 1.5;
  text-align: center;
}

/* 前三名用强调色，让人一眼看出"榜" */
.hot-rank-top {
  color: var(--accent);
}

.hot-body {
  min-width: 0;
}

.hot-snippet {
  display: block;
  font-size: 13px;
  color: var(--text-1);
  line-height: 1.45;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-word;
}

.hot-meta {
  display: block;
  margin-top: 2px;
  font-size: 11px;
  color: var(--text-3);
}

.topic-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.topic-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px 10px;
  font-size: 12px;
  color: var(--text-2);
  background: var(--tag-bg);
  border: 1px solid transparent;
  border-radius: 999px;
  cursor: pointer;
  transition: color 0.15s ease, border-color 0.15s ease;
}

.topic-chip:hover,
.topic-active {
  color: var(--accent);
  border-color: var(--accent);
}

.topic-count {
  font-size: 11px;
  color: var(--text-3);
}

/* 纯展示话题（未绑定标签）：不可点、样式更弱，避免用户以为"点了没反应" */
.topic-static {
  opacity: 0.55;
  cursor: default;
}

@media (max-width: 1200px) {
  .home-body {
    grid-template-columns: minmax(0, 1fr);
  }

  .rail {
    display: none;
  }
}

.tag-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 16px;
}

.tag-item {
  cursor: pointer;
  --el-tag-bg-color: var(--tag-bg);
  --el-tag-border-color: transparent;
  --el-tag-text-color: var(--text-2);
  transition: transform 0.15s ease, color 0.2s ease, background-color 0.2s ease;
}

.tag-item:hover {
  transform: translateY(-1px);
  color: var(--accent);
}

.tag-active {
  --el-tag-bg-color: var(--accent);
  --el-tag-text-color: var(--accent-contrast);
}

.search-hint {
  color: var(--text-3);
  font-size: 13px;
  margin-bottom: 12px;
}

.feed {
  min-height: 200px;
}

.feed-failed {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  padding: 40px 0;
}

.failed-text {
  color: var(--text-3);
  font-size: 13px;
}

.feed-sentinel {
  text-align: center;
  color: var(--text-3);
  font-size: 12px;
  padding: 12px 0 4px;
}

.school-tip {
  color: var(--text-2);
  font-size: 13px;
  margin: 0 0 12px;
}
</style>
