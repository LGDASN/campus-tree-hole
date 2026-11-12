<template>
  <div class="content">
    <div class="tag-row">
      <el-tag
        v-for="tag in emotionTags.filter((t) => t.value !== 'none')"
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
import { getPosts, searchPosts } from '@/api/post'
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
}

onMounted(async () => {
  if (await ensureSchool()) await feed.reset()
  observer = new IntersectionObserver(
    (entries) => {
      if (entries[0].isIntersecting) feed.loadMore()
    },
    { rootMargin: '200px' },
  )
  if (sentinel.value) observer.observe(sentinel.value)
})

onBeforeUnmount(() => observer?.disconnect())

watch(keyword, async () => { await feed.reset() })
watch(activeTag, async () => { await feed.reset() })
</script>

<style scoped>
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
