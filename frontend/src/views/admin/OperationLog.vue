<template>
  <div class="operation-log">
    <!-- 筛选(契约 3.11.3) -->
    <div class="toolbar">
      <el-select v-model="filters.action" class="toolbar-item" style="width: 180px" placeholder="全部操作类型" @change="reload">
        <el-option value="" label="全部操作类型" />
        <el-option
          v-for="item in actionOptions"
          :key="item.action"
          :value="item.action"
          :label="`${item.action}（${item.count}）`"
        />
      </el-select>
      <el-select v-model="filters.targetType" class="toolbar-item" style="width: 130px" placeholder="全部目标类型" @change="reload">
        <el-option value="" label="全部目标类型" />
        <el-option value="user" label="用户" />
        <el-option value="post" label="帖子" />
        <el-option value="comment" label="评论" />
        <el-option value="word" label="词条" />
        <el-option value="school" label="学校" />
        <el-option value="topic" label="话题" />
        <el-option value="config" label="配置" />
      </el-select>
      <el-input
        v-model.trim="filters.targetId"
        placeholder="目标 ID"
        clearable
        class="toolbar-item"
        style="width: 110px"
        @keyup.enter="reload"
        @clear="reload"
      />
      <el-input
        v-model.trim="filters.operatorId"
        placeholder="操作人 ID"
        clearable
        class="toolbar-item"
        style="width: 110px"
        @keyup.enter="reload"
        @clear="reload"
      />
      <el-date-picker
        v-model="filters.range"
        type="datetimerange"
        start-placeholder="开始时间"
        end-placeholder="结束时间"
        class="toolbar-item"
        style="width: 340px"
        @change="reload"
      />
      <el-button class="tap-target" @click="resetFilters">重置</el-button>
      <el-button class="export-btn" :loading="exporting" @click="exportLogs">
        <el-icon><Download /></el-icon>
        <span>导出 CSV</span>
      </el-button>
    </div>

    <p class="toolbar-note">
      操作日志只增不删（审计要求）；导出沿用当前筛选条件，单次上限 10000 条
    </p>

    <!-- 加载失败给重试入口,避免误显示「暂无数据」 -->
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
        <el-table-column prop="action" label="操作类型" width="190" />
        <el-table-column label="目标" width="150" class-name="col-id">
          <template #default="{ row }">{{ row.targetType || '-' }} #{{ row.targetId ?? '-' }}</template>
        </el-table-column>
        <el-table-column prop="reason" label="理由" min-width="160" show-overflow-tooltip />
        <el-table-column label="快照" width="100" fixed="right">
          <template #default="{ row }">
            <el-button text size="small" type="primary" @click="snapshotRow = row">对比</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <EmptyState description="没有匹配的操作日志" />
        </template>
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
    <el-dialog v-model="snapshotVisible" class="admin-modal log-modal" width="680px" align-center>
      <template #header>
        <div class="modal-head">
          <h3 class="modal-title">变更前后快照</h3>
          <p class="modal-sub">
            {{ snapshotRow ? `${snapshotRow.action} · ${snapshotRow.targetType || '-'} #${snapshotRow.targetId ?? '-'}` : '' }}
          </p>
        </div>
      </template>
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
      <template #footer>
        <div class="modal-footer">
          <span class="footer-note">日志只读，不提供删除入口</span>
          <div class="footer-actions">
            <el-button class="btn-cancel" @click="snapshotRow = null">关闭</el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { exportOperationLogs, getOperationLogActions, getOperationLogs } from '@/api/admin'
import { formatDateTime } from '@/utils/datetime'
import EmptyState from '@/components/EmptyState.vue'

const list = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
const loadFailed = ref(false)
const exporting = ref(false)
const actionOptions = ref([])
const filters = reactive({ action: '', targetType: '', targetId: '', operatorId: '', range: null })

const snapshotRow = ref(null)
const snapshotVisible = computed({
  get: () => !!snapshotRow.value,
  set: (v) => { if (!v) snapshotRow.value = null },
})

function prettyJson(raw) {
  if (raw == null || raw === '') return '(无)'
  try {
    return JSON.stringify(typeof raw === 'string' ? JSON.parse(raw) : raw, null, 2)
  } catch {
    // 快照不一定是合法 JSON（历史数据）—— 原样展示比报错好
    return String(raw)
  }
}

/** 列表与导出共用同一份筛选参数，保证「看到的」与「导出的」一致 */
function buildQuery() {
  return {
    operatorId: filters.operatorId || undefined,
    action: filters.action || undefined,
    targetType: filters.targetType || undefined,
    targetId: filters.targetId || undefined,
    startTime: filters.range?.[0] ? new Date(filters.range[0]).toISOString() : undefined,
    endTime: filters.range?.[1] ? new Date(filters.range[1]).toISOString() : undefined,
  }
}

function validateFilters() {
  for (const [key, value] of [['目标 ID', filters.targetId], ['操作人 ID', filters.operatorId]]) {
    if (value && !/^\d+$/.test(value)) {
      ElMessage.warning(`${key}需为数字`)
      return false
    }
  }
  return true
}

async function loadActions() {
  try {
    actionOptions.value = await getOperationLogActions()
  } catch {
    // 筛选项加载失败不影响列表；保留空下拉
  }
}

async function load() {
  if (!validateFilters()) return
  loading.value = true
  loadFailed.value = false
  try {
    const d = await getOperationLogs({ ...buildQuery(), page: page.value, size: size.value })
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
  filters.operatorId = ''
  filters.range = null
  reload()
}

/** 导出：后端生成 CSV（UTF-8 BOM），前端只负责触发下载 */
async function exportLogs() {
  if (!validateFilters()) return
  exporting.value = true
  try {
    const res = await exportOperationLogs(buildQuery())
    if (!res?.content) {
      ElMessage.info('当前筛选条件下没有可导出的日志')
      return
    }
    const blob = new Blob([res.content], { type: 'text/csv;charset=utf-8;' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = res.fileName || 'operation-logs.csv'
    document.body.appendChild(link)
    link.click()
    link.remove()
    // 延迟回收：部分浏览器在 click 后仍在读取 blob，立即 revoke 会下载到空文件
    setTimeout(() => URL.revokeObjectURL(url), 1000)
    const suffix = res.truncated ? '（超过 10000 条上限，已截断，请缩小时间范围）' : ''
    ElMessage.success(`已导出 ${res.exported} 条日志${suffix}`)
  } finally {
    exporting.value = false
  }
}

onMounted(async () => {
  await Promise.all([loadActions(), load()])
})
</script>

<style scoped>
.toolbar {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}

.export-btn {
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 14px;
  border: 1px solid #dbe3f3;
  border-radius: 8px;
  background: #f7f9fe;
  color: #3f63c4;
  font-size: 13px;
}

.export-btn:hover,
.export-btn:focus {
  border-color: #b9c7ea;
  background: #eef3fc;
  color: #3f63c4;
}

.toolbar-note {
  margin: 0 2px 14px;
  font-size: 12px;
  color: #98a2b3;
}

.log-table {
  background: #fff;
  border-radius: 14px;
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
  color: #98a2b3;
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
  color: #5a6474;
}

.snapshot-pre {
  margin: 0;
  padding: 10px 12px;
  border: 1px solid #f0f2f6;
  border-radius: 10px;
  background: #fafbfc;
  font-size: 12px;
  line-height: 1.65;
  color: #1f2733;
  white-space: pre-wrap;
  word-break: break-all;
  max-height: 320px;
  overflow: auto;
}

@media (max-width: 720px) {
  .export-btn {
    margin-left: 0;
  }
}
</style>
