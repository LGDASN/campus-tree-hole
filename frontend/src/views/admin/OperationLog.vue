<template>
  <div class="operation-log">
    <!-- 筛选(契约 3.11.3) -->
    <div class="toolbar">
      <el-select v-model="filters.action" class="toolbar-item" style="width: 150px" @change="reload">
        <el-option value="" label="全部操作类型" />
        <el-option value="BAN_USER" label="BAN_USER 封禁" />
        <el-option value="BLOCK_POST" label="BLOCK_POST 屏蔽" />
        <el-option value="EDIT_WORD" label="EDIT_WORD 词库" />
        <el-option value="EDIT_SCHOOL" label="EDIT_SCHOOL 学校" />
        <el-option value="EDIT_AI_CONFIG" label="EDIT_AI_CONFIG" />
        <el-option value="EDIT_PARAM" label="EDIT_PARAM 参数" />
      </el-select>
      <el-select v-model="filters.targetType" class="toolbar-item" style="width: 130px" @change="reload">
        <el-option value="" label="全部目标类型" />
        <el-option value="user" label="用户" />
        <el-option value="post" label="帖子" />
        <el-option value="comment" label="评论" />
        <el-option value="word" label="词条" />
        <el-option value="config" label="配置" />
      </el-select>
      <el-input v-model.trim="filters.targetId" placeholder="目标 ID" clearable class="toolbar-item" style="width: 120px" @keyup.enter="reload" @clear="reload" />
      <el-date-picker v-model="filters.range" type="datetimerange" start-placeholder="开始时间" end-placeholder="结束时间" class="toolbar-item" style="width: 340px" @change="reload" />
      <el-button class="tap-target" @click="resetFilters">重置</el-button>
    </div>

    <!-- 阶段六 2.3:加载失败给重试入口,避免误显示「暂无数据」 -->
    <div v-if="loadFailed" class="list-failed">
      <p class="failed-text">加载失败，请检查网络后重试</p>
      <el-button class="tap-target" type="primary" @click="load">重试</el-button>
    </div>
    <template v-else>
      <el-table v-loading="loading" :data="list" class="log-table">
        <el-table-column label="时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作人" width="140" class-name="col-id">
          <template #default="{ row }">#{{ row.operatorId }}（{{ row.operatorRole }}）</template>
        </el-table-column>
        <el-table-column prop="action" label="操作类型" width="150" />
        <el-table-column label="目标" width="150" class-name="col-id">
          <template #default="{ row }">{{ row.targetType || '-' }} #{{ row.targetId ?? '-' }}</template>
        </el-table-column>
        <el-table-column prop="reason" label="理由" min-width="160" show-overflow-tooltip />
        <el-table-column label="快照" width="100" fixed="right">
          <template #default="{ row }">
            <el-button text size="small" type="primary" @click="snapshotRow = row">对比</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        class="pagination"
        layout="total, prev, pager, next, sizes"
        :total="total"
        v-model:current-page="page"
        v-model:page-size="size"
        :page-sizes="[10, 20, 50]"
        @current-change="load"
        @size-change="reload"
      />
    </template>

    <!-- 快照对比弹窗(只读展示,无删除入口 —— NFR-S-010) -->
    <el-dialog v-model="snapshotVisible" title="变更前后快照" width="640px">
      <div v-if="snapshotRow" class="snapshot-grid">
        <div class="snapshot-col">
          <h4 class="snapshot-title">变更前</h4>
          <pre class="snapshot-pre">{{ prettyJson(snapshotRow.beforeSnapshot) }}</pre>
        </div>
        <div class="snapshot-col">
          <h4 class="snapshot-title">变更后</h4>
          <pre class="snapshot-pre">{{ prettyJson(snapshotRow.afterSnapshot) }}</pre>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { getOperationLogs } from '@/api/admin'
import { formatDateTime } from '@/utils/datetime'

const list = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
const loadFailed = ref(false)
const filters = reactive({ action: '', targetType: '', targetId: '', range: null })

const snapshotRow = ref(null)
const snapshotVisible = computed({
  get: () => !!snapshotRow.value,
  set: (v) => { if (!v) snapshotRow.value = null },
})

function prettyJson(obj) {
  return obj == null ? '(无)' : JSON.stringify(obj, null, 2)
}

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    const d = await getOperationLogs({
      action: filters.action || undefined,
      targetType: filters.targetType || undefined,
      targetId: filters.targetId || undefined,
      startTime: filters.range?.[0] ? new Date(filters.range[0]).toISOString() : undefined,
      endTime: filters.range?.[1] ? new Date(filters.range[1]).toISOString() : undefined,
      page: page.value,
      size: size.value,
    })
    list.value = d.list
    total.value = d.total
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function reload() {
  page.value = 1
  await load()
}

function resetFilters() {
  filters.action = ''
  filters.targetType = ''
  filters.targetId = ''
  filters.range = null
  reload()
}

onMounted(load)
</script>

<style scoped>
.toolbar {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.log-table {
  background: var(--surface);
  border-radius: var(--radius-lg);
  overflow: hidden;
}

.pagination {
  margin-top: 14px;
  justify-content: flex-end;
}

.list-failed {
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

.snapshot-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.snapshot-title {
  margin: 0 0 8px;
  font-size: 13px;
  color: var(--text-2);
}

.snapshot-pre {
  margin: 0;
  padding: 10px;
  background: var(--tag-bg);
  border-radius: var(--radius-md);
  font-size: 12px;
  color: var(--text-1);
  white-space: pre-wrap;
  word-break: break-all;
  max-height: 320px;
  overflow: auto;
}
</style>
