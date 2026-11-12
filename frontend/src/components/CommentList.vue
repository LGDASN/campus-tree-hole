<template>
  <div class="comment-list">
    <h4 class="comment-title">评论 ({{ comments.length }})</h4>

    <div v-loading="loading" class="comment-body">
      <div v-if="loadFailed" class="comment-failed">
        <el-button class="tap-target" text type="primary" @click="load">加载失败，点击重试</el-button>
      </div>

      <template v-else>
        <EmptyState v-if="comments.length === 0" description="还没有评论，来说两句吧" />

        <div v-for="c in comments" :key="c.commentId" class="comment-item">
          <div class="comment-head">
            <span class="comment-avatar" :style="{ background: avatarColor(c.avatarSeed || c.displayName) }">
              {{ (c.displayName || '匿')[0] }}
            </span>
            <span class="comment-name">{{ c.displayName }}</span>
            <el-tag v-if="c.isAuthor" size="small" class="author-tag">楼主</el-tag>
            <el-tag v-if="c.status === 'pending'" size="small" type="warning" class="pending-tag">审核中</el-tag>
            <span class="comment-time">{{ timeAgo(c.createdAt) }}</span>
          </div>
          <p class="comment-content">{{ c.content }}</p>
          <button class="reply-btn tap-target" type="button" @click="startReply(c)">回复</button>

          <div class="comment-replies">
            <div v-for="r in c.replies || []" :key="r.commentId" class="reply-item">
              <span class="reply-name">{{ r.displayName }}</span>
              <el-tag v-if="r.isAuthor" size="small" class="author-tag">楼主</el-tag>
              <el-tag v-if="r.status === 'pending'" size="small" type="warning" class="pending-tag">审核中</el-tag>
              <span class="reply-text">{{ r.content }}</span>
              <span class="comment-time">{{ timeAgo(r.createdAt) }}</span>
            </div>
            <button
              v-if="!expanded[c.commentId] && (c.replies || []).length >= 3"
              class="more-btn tap-target"
              type="button"
              @click="expandReplies(c)"
            >
              展开更多回复
            </button>
          </div>
        </div>
      </template>
    </div>

    <div class="comment-input">
      <template v-if="userStore.isLoggedIn">
        <el-input
          v-model="inputText"
          type="textarea"
          :rows="2"
          maxlength="1000"
          :placeholder="replyTo ? `回复 @${replyTo.displayName}…` : '说点什么…（1-1000 字）'"
        />
        <div class="input-actions">
          <el-button v-if="replyTo" text size="small" @click="cancelReply">取消回复</el-button>
          <el-button class="tap-target" type="primary" size="small" :loading="sending" @click="send">
            发布评论
          </el-button>
        </div>
      </template>
      <router-link v-else :to="{ path: '/login', query: { redirect: currentPath } }" class="login-hint">
        登录后参与评论
      </router-link>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { createComment, getComments } from '@/api/post'
import { useUserStore } from '@/stores/user'
import { avatarColor } from '@/utils/avatar'
import { timeAgo } from '@/utils/timeAgo'
import EmptyState from '@/components/EmptyState.vue'

const props = defineProps({
  postId: { type: [Number, String], required: true },
})

const router = useRouter()
const userStore = useUserStore()

const comments = ref([])
const loading = ref(true)
const loadFailed = ref(false)
const inputText = ref('')
const replyTo = ref(null) // { commentId, displayName }
const sending = ref(false)
const expanded = ref({}) // commentId -> 已展开全部回复

const currentPath = computed(() => window.location.pathname + window.location.search)

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    const res = await getComments(props.postId)
    comments.value = res.list || []
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function expandReplies(parent) {
  if (expanded.value[parent.commentId]) return
  // 契约 3.5.2：展开更多带 parentId 再调本接口
  const res = await getComments(props.postId, { parentId: parent.commentId })
  parent.replies = res.list || []
  expanded.value[parent.commentId] = true
}

function startReply(c) {
  if (!userStore.isLoggedIn) {
    router.push({ path: '/login', query: { redirect: currentPath.value } })
    return
  }
  replyTo.value = { commentId: c.commentId, displayName: c.displayName }
  inputText.value = `回复 @${c.displayName}：`
}

function cancelReply() {
  replyTo.value = null
  inputText.value = ''
}

async function send() {
  if (!userStore.isLoggedIn) {
    router.push({ path: '/login', query: { redirect: currentPath.value } })
    return
  }
  const text = inputText.value.trim()
  if (!text) return
  const target = replyTo.value
  sending.value = true
  try {
    const res = await createComment(props.postId, { content: text, parentId: target?.commentId ?? null })
    if (res.status === 'pending') {
      ElMessage.info('评论正在审核，通过后展示')
      replyTo.value = null
      inputText.value = ''
      return
    }
    if (target) {
      // 已有展开数据的父评论:先拉全量再定位(新回复一定在其中),否则直接本地追加
      const parent = comments.value.find((c) => c.commentId === target.commentId)
      if (parent) {
        if (expanded.value[target.commentId]) {
          parent.replies = [...(parent.replies || []), { commentId: res.commentId, displayName: res.displayName, avatarSeed: '', content: text, likeCount: 0, createdAt: res.createdAt, replies: [], isAuthor: false }]
        } else {
          await expandReplies(parent)
        }
      }
    } else {
      comments.value = [...comments.value, { commentId: res.commentId, displayName: res.displayName, avatarSeed: '', content: text, isAuthor: false, likeCount: 0, createdAt: res.createdAt, replies: [], status: res.status }]
    }
    replyTo.value = null
    inputText.value = ''
  } finally {
    sending.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.comment-title {
  margin: 0 0 12px;
  font-size: 15px;
  color: var(--text-1);
}

.comment-item {
  padding: 12px 0;
  border-bottom: 1px solid var(--border);
}

.comment-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.comment-avatar {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-size: 12px;
  flex-shrink: 0;
}

.comment-name {
  color: var(--text-2);
  font-size: 13px;
  font-weight: 600;
}

.author-tag {
  --el-tag-bg-color: color-mix(in srgb, var(--accent) 15%, transparent);
  --el-tag-border-color: transparent;
  --el-tag-text-color: var(--accent);
  border-radius: 999px;
  height: 20px;
  font-size: 11px;
}

.pending-tag {
  border-radius: 999px;
  height: 20px;
  font-size: 11px;
}

.comment-time {
  margin-left: auto;
  color: var(--text-3);
  font-size: 12px;
}

.comment-content {
  margin: 8px 0;
  font-size: 14px;
  line-height: 1.7;
  color: var(--text-1);
  white-space: pre-wrap;
  word-break: break-word;
}

.reply-btn {
  border: none;
  background: transparent;
  color: var(--text-3);
  font-size: 12px;
  cursor: pointer;
  padding: 2px 0;
}

.reply-btn:hover {
  color: var(--accent);
}

.comment-replies {
  margin-top: 8px;
  padding: 8px 12px;
  background: var(--tag-bg);
  border-radius: var(--radius-md);
}

.reply-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 4px 0;
  font-size: 13px;
  flex-wrap: wrap;
}

.reply-name {
  color: var(--text-2);
  font-weight: 600;
}

.reply-text {
  color: var(--text-1);
}

.more-btn {
  border: none;
  background: transparent;
  color: var(--accent);
  font-size: 12px;
  cursor: pointer;
  padding: 4px 0;
}

.comment-input {
  margin-top: 14px;
}

.input-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 8px;
}

.login-hint {
  color: var(--accent);
  font-size: 13px;
}

.comment-failed {
  text-align: center;
  padding: 16px 0;
}
</style>
