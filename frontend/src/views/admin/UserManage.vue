<template>
  <div class="user-manage">
    <div class="toolbar">
      <el-input v-model.trim="filters.phone" placeholder="手机号(精确)" clearable class="toolbar-item" style="width: 160px" @keyup.enter="reload" @clear="reload" />
      <el-select v-model="filters.status" class="toolbar-item" style="width: 120px" placeholder="全部状态" @change="reload">
        <el-option value="" label="全部状态" />
        <el-option value="normal" label="正常" />
        <el-option value="muted" label="禁言" />
        <el-option value="limited" label="限流" />
        <el-option value="banned" label="封禁" />
      </el-select>
      <el-select v-model="filters.role" class="toolbar-item" style="width: 110px" placeholder="全部角色" @change="reload">
        <el-option value="" label="全部角色" />
        <el-option value="user" label="用户" />
        <el-option value="auditor" label="审核员" />
        <el-option value="admin" label="管理员" />
      </el-select>
    </div>

    <!-- 阶段六 2.3:加载失败给重试入口,避免误显示「暂无数据」 -->
    <div v-if="loadFailed" class="list-failed">
      <p class="failed-text">加载失败，请检查网络后重试</p>
      <el-button class="tap-target" type="primary" @click="load">重试</el-button>
    </div>
    <template v-else>
      <el-table v-loading="loading" :data="list" class="user-table">
        <el-table-column prop="userId" label="ID" width="88" class-name="col-id" />
        <el-table-column prop="phone" label="手机号" width="120">
          <!-- 契约 3.11.1:后端已脱敏,前端直接展示,不做二次处理 -->
        </el-table-column>
        <el-table-column prop="school" label="学校" min-width="110" />
        <el-table-column label="角色" width="90">
          <template #default="{ row }">{{ roleNames[row.role] || row.role }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTagTypes[row.status] || 'info'">{{ statusNames[row.status] || row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="禁言至" width="170">
          <template #default="{ row }">{{ row.banUntil ? formatDateTime(row.banUntil) : '-' }}</template>
        </el-table-column>
        <el-table-column prop="banReason" label="处罚原因" min-width="120" show-overflow-tooltip />
        <el-table-column prop="postCount" label="发帖" width="70" />
        <el-table-column prop="violationCount" label="违规" width="70" />
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button text size="small" type="primary" :disabled="row.role === 'admin'" @click="openDialog(row)">处置</el-button>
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

    <!-- ⭐ 处置用户弹窗：简约 B 端模态框 —— 标题加粗、用户信息弱化、
         分段选择清晰、天数控件精致、原因输入区加高、底部按钮主次分明 -->
    <el-dialog
      v-model="dialogVisible"
      class="admin-modal user-modal"
      width="520px"
      align-center
      :close-on-click-modal="false"
      @closed="onDialogClosed"
    >
      <template #header>
        <div class="modal-head">
          <h3 class="modal-title">处置用户</h3>
          <p class="modal-sub">处置立即生效，并通过站内通知告知用户</p>
        </div>
      </template>

      <div v-if="current" class="modal-body">
        <div class="user-line">
          <span class="user-line-main">用户 #{{ current.userId }}（{{ current.phone }}）</span>
          <span class="user-line-status">当前：{{ currentStatusText }}</span>
        </div>

        <div class="field-block">
          <div class="field-head">
            <span class="field-label">处置方式</span>
            <span class="field-hint">限流：可发布但不进首页；封禁：无法登录发帖</span>
          </div>
          <div class="segmented" role="group" aria-label="处置方式">
            <button
              v-for="opt in STATUS_OPTIONS"
              :key="opt.value"
              type="button"
              class="seg"
              :class="{ 'is-active': form.status === opt.value }"
              :aria-pressed="form.status === opt.value"
              @click="form.status = opt.value"
            >
              {{ opt.label }}
            </button>
          </div>
        </div>

        <div v-if="needsDays" class="field-block days-row">
          <div class="field-head">
            <span class="field-label">处置天数 <em>0 = 永久</em></span>
            <span class="field-hint">到期自动解除，也可随时恢复</span>
          </div>
          <AdminNumberStepper v-model="form.banDays" :min="0" :max="365" />
        </div>

        <div class="field-block">
          <div class="field-head">
            <span class="field-label">处置原因 <em>必填</em></span>
            <span class="field-hint">{{ form.reason.length }}/500</span>
          </div>
          <el-input
            v-model.trim="form.reason"
            type="textarea"
            :rows="4"
            maxlength="500"
            resize="none"
            placeholder="写明原因，用户会看到这条说明，并记入操作日志"
          />
        </div>
      </div>

      <template #footer>
        <div class="modal-footer">
          <span class="footer-note">处置原因会同时告知用户并写入操作日志</span>
          <div class="footer-actions">
            <el-button class="btn-cancel" @click="dialogVisible = false">取消</el-button>
            <el-button class="btn-confirm" type="primary" :loading="submitting" @click="submit">
              确认处置
            </el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getAdminUsers, updateUserStatus } from '@/api/admin'
import { formatDateTime } from '@/utils/datetime'
import AdminNumberStepper from '@/components/AdminNumberStepper.vue'

const roleNames = { user: '用户', auditor: '审核员', admin: '管理员' }
const statusNames = { normal: '正常', muted: '禁言', limited: '限流', banned: '封禁' }
const statusTagTypes = { normal: 'success', muted: 'warning', limited: 'primary', banned: 'danger' }

const STATUS_OPTIONS = [
  { value: 'normal', label: '恢复正常' },
  { value: 'muted', label: '禁言' },
  { value: 'limited', label: '限流' },
  { value: 'banned', label: '封禁' },
]

const list = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
const loadFailed = ref(false)
const filters = reactive({ phone: '', status: '', role: '' })

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    const d = await getAdminUsers({
      phone: filters.phone || undefined,
      status: filters.status || undefined,
      role: filters.role || undefined,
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
  // 阶段六 minor ⑥:11 位手机号前置校验,非法输入不发请求
  if (filters.phone && !/^1\d{10}$/.test(filters.phone)) {
    ElMessage.warning('手机号需为 11 位数字')
    return
  }
  page.value = 1
  await load()
}

// —— 处置(契约 3.11.2:muted/banned 必填天数;reason 必填;二次确认) ——
const dialogVisible = ref(false)
const current = ref(null)
const submitting = ref(false)
const form = reactive({ status: 'muted', banDays: 7, reason: '' })

/** 仅禁言/封禁需要天数；恢复与限流不传 banDays */
const needsDays = computed(() => form.status === 'muted' || form.status === 'banned')

/** 用户当前状态（带到期时间，便于判断"再处置"的起点） */
const currentStatusText = computed(() => {
  const u = current.value
  if (!u) return '-'
  const base = statusNames[u.status] || u.status
  if ((u.status === 'muted' || u.status === 'banned') && u.banUntil) {
    return `${base}至 ${formatDateTime(u.banUntil)}`
  }
  return base
})

function openDialog(row) {
  current.value = row
  // 默认沿用"禁言 7 天"，这是最常见的处置；原因必须由管理员重新填写
  Object.assign(form, { status: 'muted', banDays: 7, reason: '' })
  dialogVisible.value = true
}

function onDialogClosed() {
  current.value = null
  form.reason = ''
}

async function submit() {
  if (!current.value) return
  if (!form.reason.trim()) {
    ElMessage.warning('处置原因必填')
    return
  }
  if (needsDays.value) {
    const days = form.banDays
    if (days == null || !Number.isInteger(days) || days < 0 || days > 365) {
      ElMessage.warning('处置天数需为 0-365 的整数（0 = 永久）')
      return
    }
  }
  submitting.value = true
  try {
    // 10003(处置管理员)由 request 层 toast;后端已兜底,前端同时禁用了管理员行按钮
    await updateUserStatus(current.value.userId, {
      status: form.status,
      banDays: needsDays.value ? form.banDays : undefined,
      reason: form.reason.trim(),
    })
    ElMessage.success(
      form.status === 'normal'
        ? `已恢复正常：用户 #${current.value.userId}`
        : `已处置：用户 #${current.value.userId}`,
    )
    dialogVisible.value = false
    await load()
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.toolbar {
  display: flex;
  gap: 10px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}

.user-table {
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

/* ---- 用户信息：整行弱化为浅灰，不与标题抢层级 ---- */
.user-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 12px;
  border: 1px solid #f0f2f6;
  border-radius: 10px;
  background: #fafbfc;
}

.user-line-main {
  font-size: 13px;
  color: #8b95a6;
  font-variant-numeric: tabular-nums;
}

.user-line-status {
  font-size: 12px;
  color: #a4adbb;
  white-space: nowrap;
}

/* ---- 天数：独立成一块浅底区域，左侧标签 + 右侧增减器 ---- */
.days-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 12px 14px;
  border: 1px solid #f0f2f6;
  border-radius: 10px;
  background: #fafbfc;
}

.days-row .field-head {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  margin-bottom: 0;
}

@media (max-width: 560px) {
  .user-line {
    flex-direction: column;
    align-items: flex-start;
    gap: 4px;
  }

  .modal-footer {
    flex-direction: column;
    align-items: stretch;
  }

  .footer-actions {
    justify-content: flex-end;
  }
}
</style>
