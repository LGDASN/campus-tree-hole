<template>
  <div class="anonymous-badge">
    <span class="anon-label">你将显示为：</span>
    <template v-if="loading">
      <span class="anon-name">生成中…</span>
    </template>
    <template v-else-if="loadFailed">
      <button class="retry-btn tap-target" type="button" @click="load">加载失败，点击重试</button>
    </template>
    <template v-else-if="identity">
      <span class="anon-avatar">{{ initial }}</span>
      <span class="anon-name">{{ identity.displayName }}</span>
      <el-button
        v-if="showRefresh"
        class="tap-target"
        text
        circle
        size="small"
        title="换一个"
        :loading="refreshing"
        @click="regenerate"
      >
        <el-icon><Refresh /></el-icon>
      </el-button>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import { getAnonymousIdentity, regenerateIdentity } from '@/api/user'

// 发布前匿名身份预览（接口文档 3.3.1 / 3.3.2）：
// 自取数 —— mount 时获取候选身份；「换一个」带 exclude 当前昵称（避免“点了没反应”）。
// v-model 输出身份对象，供发布页在提交时回传 anonymousIdentityId。
const props = defineProps({
  postId: { type: Number, default: null }, // 发布新帖不传；评论/编辑已有帖时传
  modelValue: { type: Object, default: null },
  showRefresh: { type: Boolean, default: false },
})
const emit = defineEmits(['update:modelValue'])

const loading = ref(true)
const loadFailed = ref(false)
const refreshing = ref(false)
const identity = ref(null)

const initial = computed(() => (identity.value?.displayName || '匿').slice(0, 1))

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    const params = props.postId ? { postId: props.postId, scope: 'post' } : { scope: 'post' }
    identity.value = await getAnonymousIdentity(params)
    emit('update:modelValue', identity.value)
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function regenerate() {
  if (!identity.value) return
  refreshing.value = true
  try {
    // 3.3.2：exclude 当前昵称，避免随机撞上同一个
    const next = await regenerateIdentity({
      postId: props.postId,
      scope: 'post',
      exclude: identity.value.displayName,
    })
    identity.value = next
    emit('update:modelValue', next)
  } finally {
    refreshing.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.anonymous-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.anon-label {
  color: var(--text-3);
  font-size: 13px;
}

.anon-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border-radius: 50%;
  background: var(--gradient);
  color: var(--accent-contrast);
  font-size: 13px;
  box-shadow: 0 2px 8px var(--bg-glow-a);
}

.anon-name {
  color: var(--text-1);
  font-size: 14px;
  font-weight: 600;
}

.retry-btn {
  border: none;
  background: transparent;
  color: var(--accent);
  font-size: 13px;
  cursor: pointer;
  padding: 4px 0;
}
</style>
