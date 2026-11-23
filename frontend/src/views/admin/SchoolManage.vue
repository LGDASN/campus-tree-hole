<template>
  <div class="school-manage">
    <div class="toolbar">
      <el-input
        v-model.trim="keyword"
        placeholder="搜索学校名称"
        clearable
        class="toolbar-item search-input"
      >
        <template #prefix>
          <el-icon><Search /></el-icon>
        </template>
      </el-input>
      <el-select v-model="statusFilter" class="toolbar-item" style="width: 120px" placeholder="全部状态">
        <el-option value="" label="全部状态" />
        <el-option value="enabled" label="启用中" />
        <el-option value="disabled" label="已停用" />
      </el-select>
      <el-button type="primary" class="tap-target" @click="openCreate">
        <el-icon><Plus /></el-icon>
        <span>新增学校</span>
      </el-button>
      <span class="toolbar-hint">停用后新用户无法选择该校，存量用户不受影响；仅无数据的学校可改名/删除</span>
    </div>

    <!-- 加载失败给重试入口,避免误显示「暂无数据」 -->
    <div v-if="loadFailed" class="list-failed">
      <p class="failed-text">加载失败，请检查网络后重试</p>
      <el-button class="tap-target" type="primary" @click="load">重试</el-button>
    </div>
    <template v-else>
      <el-table v-loading="loading" :data="filteredList" class="school-table">
        <el-table-column prop="id" label="ID" width="80" class-name="col-id" />
        <el-table-column label="学校名称" min-width="180">
          <template #default="{ row }">
            <span class="school-name">{{ row.name }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? '启用中' : '已停用' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="用户数" width="92">
          <template #default="{ row }">
            <span class="num" :class="{ 'is-zero': !row.userCount }">{{ row.userCount }}</span>
          </template>
        </el-table-column>
        <el-table-column label="帖子数" width="92">
          <template #default="{ row }">
            <span class="num" :class="{ 'is-zero': !row.postCount }">{{ row.postCount }}</span>
          </template>
        </el-table-column>
        <el-table-column label="启用 / 停用" width="110">
          <template #default="{ row }">
            <el-switch
              :model-value="row.enabled"
              :loading="togglingId === row.id"
              @click="toggleStatus(row)"
            />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <el-button
              link
              type="primary"
              size="small"
              :disabled="!canMutate(row)"
              :title="canMutate(row) ? '' : '该校已有用户或帖子，不能改名（会破坏历史数据）'"
              @click="openEdit(row)"
            >
              编辑
            </el-button>
            <el-button
              link
              type="danger"
              size="small"
              :disabled="!canDelete(row)"
              :title="deleteHint(row)"
              @click="removeSchool(row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
        <template #empty>
          <EmptyState description="没有匹配的学校" />
        </template>
      </el-table>

      <p class="table-note">
        改名与删除只对「没有用户、没有帖子」的学校开放 —— 用户与帖子保存的是学校名称，改名会让历史数据指向不存在的学校。
        仍在使用的学校请用「停用」（可随时恢复，存量数据不受影响）。
      </p>
    </template>

    <!-- 新增 / 编辑：同一个弹窗，字段结构一致，避免两套表单漂移 -->
    <el-dialog
      v-model="editorVisible"
      class="admin-modal school-modal"
      width="480px"
      align-center
      :close-on-click-modal="false"
      @closed="resetEditor"
    >
      <template #header>
        <div class="modal-head">
          <h3 class="modal-title">{{ editing ? '编辑学校' : '新增学校' }}</h3>
          <p class="modal-sub">
            {{ editing ? '改名会写入操作日志；仅在无用户、无帖子时允许' : '新增后默认启用，立即出现在注册选项中' }}
          </p>
        </div>
      </template>

      <div class="modal-body">
        <div class="field-block">
          <div class="field-head">
            <span class="field-label">学校名称</span>
            <span class="field-hint">1-128 字符，全局唯一</span>
          </div>
          <el-input
            v-model.trim="editorForm.name"
            maxlength="128"
            show-word-limit
            placeholder="例如：演示大学"
            @keyup.enter="submitEditor"
          />
        </div>

        <div class="field-block">
          <div class="field-head">
            <span class="field-label">操作理由 <em>必填</em></span>
            <span class="field-hint">写入操作日志，便于追溯</span>
          </div>
          <el-input
            v-model.trim="editorForm.reason"
            type="textarea"
            :rows="3"
            maxlength="500"
            resize="none"
            placeholder="例如：本学期新增招生学校"
          />
        </div>
      </div>

      <template #footer>
        <div class="modal-footer">
          <span class="footer-note">学校白名单决定注册时的可选项</span>
          <div class="footer-actions">
            <el-button class="btn-cancel" @click="editorVisible = false">取消</el-button>
            <el-button class="btn-confirm" type="primary" :loading="saving" @click="submitEditor">
              {{ editing ? '保存修改' : '确认新增' }}
            </el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { createSchool, deleteSchool, getAdminSchools, updateSchool, updateSchoolStatus } from '@/api/school'
import EmptyState from '@/components/EmptyState.vue'

const list = ref([])
const loading = ref(true)
const loadFailed = ref(false)
const keyword = ref('')
const statusFilter = ref('')

const filteredList = computed(() => {
  const kw = keyword.value.trim()
  return list.value.filter((s) => {
    if (kw && !s.name.includes(kw)) return false
    if (statusFilter.value === 'enabled' && !s.enabled) return false
    if (statusFilter.value === 'disabled' && s.enabled) return false
    return true
  })
})

/** 有用户或帖子的学校不能改名/删除（user.school / post.school 存的是名称字符串） */
function canMutate(row) {
  return !row.userCount && !row.postCount
}

function canDelete(row) {
  if (!canMutate(row)) return false
  // 最后一所启用中的学校不能删：白名单为空会让所有注册被拒
  if (row.enabled) {
    const enabledCount = list.value.filter((s) => s.enabled).length
    if (enabledCount <= 1) return false
  }
  return true
}

function deleteHint(row) {
  if (row.userCount || row.postCount) return '该校仍有用户或帖子，不能删除；请改为停用'
  if (row.enabled && list.value.filter((s) => s.enabled).length <= 1) {
    return '这是最后一所启用中的学校，不能删除；请先新增其他学校'
  }
  return ''
}

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    list.value = await getAdminSchools() // 3.12.2：含停用项与统计
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}
onMounted(load)

// —— 新增 / 编辑 ——
const editorVisible = ref(false)
const editing = ref(null) // null = 新增；否则为被编辑的行
const editorForm = reactive({ name: '', reason: '' })
const saving = ref(false)

function openCreate() {
  editing.value = null
  Object.assign(editorForm, { name: '', reason: '' })
  editorVisible.value = true
}

function openEdit(row) {
  editing.value = row
  Object.assign(editorForm, { name: row.name, reason: '' })
  editorVisible.value = true
}

function resetEditor() {
  editing.value = null
  Object.assign(editorForm, { name: '', reason: '' })
}

async function submitEditor() {
  if (!editorForm.name.trim() || !editorForm.reason.trim()) {
    ElMessage.warning('学校名称与操作理由均为必填')
    return
  }
  saving.value = true
  try {
    if (editing.value) {
      await updateSchool(editing.value.id, {
        name: editorForm.name.trim(),
        reason: editorForm.reason.trim(),
      })
      ElMessage.success('已保存学校名称')
    } else {
      await createSchool({ name: editorForm.name.trim(), reason: editorForm.reason.trim() })
      ElMessage.success('已新增学校')
    }
    editorVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

// —— 启用 / 停用（3.12.4：reason 必填 + 二次确认） ——
const togglingId = ref(null)

async function toggleStatus(row) {
  const next = !row.enabled
  const actionName = next ? '启用' : '停用'
  try {
    const { value: reason } = await ElMessageBox.prompt(
      next
        ? `确认启用「${row.name}」？请输入操作理由（必填，写入操作日志）`
        : `确认停用「${row.name}」？该校现有 ${row.userCount} 名用户、${row.postCount} 条帖子。请输入操作理由（必填，写入操作日志）`,
      `${actionName}学校`,
      {
        inputPattern: /\S+/,
        inputErrorMessage: '理由必填',
        confirmButtonText: `确认${actionName}`,
        cancelButtonText: '取消',
      },
    )
    togglingId.value = row.id
    await updateSchoolStatus(row.id, { enabled: next, reason })
    ElMessage.success(`已${actionName}`)
    await load()
  } catch (e) {
    if (e === 'cancel' || e === 'close') return
    // 其余错误（如 10001 停用最后一所）由 request 层 toast 后端 message，此处不重复提示
  } finally {
    togglingId.value = null
  }
}

// —— 删除：只对空学校开放，理由必填 ——
async function removeSchool(row) {
  if (!canDelete(row)) {
    ElMessage.warning(deleteHint(row) || '当前学校不能删除')
    return
  }
  try {
    const { value: reason } = await ElMessageBox.prompt(
      `确认删除「${row.name}」？该校没有用户与帖子，删除后不可恢复。请输入操作理由（必填，写入操作日志）`,
      '删除学校',
      {
        inputPattern: /\S+/,
        inputErrorMessage: '理由必填',
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
    await deleteSchool(row.id, { reason })
    ElMessage.success('已删除学校')
    await load()
  } catch (e) {
    if (e === 'cancel' || e === 'close') return
    // 业务错误（仍被引用 / 最后一所启用学校）由 request 层 toast
  }
}
</script>

<style scoped>
.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 14px;
}

.search-input {
  width: 190px;
}

.toolbar-hint {
  font-size: 12px;
  color: #98a2b3;
}

.school-table {
  background: #fff;
  border-radius: 14px;
  overflow: hidden;
}

.school-name {
  font-weight: 500;
  color: #1f2733;
}

.num {
  font-variant-numeric: tabular-nums;
  color: #3d4655;
}

.num.is-zero {
  color: #b3bbc8;
}

.table-note {
  margin: 12px 2px 0;
  font-size: 12px;
  line-height: 1.7;
  color: #98a2b3;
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

@media (max-width: 720px) {
  .toolbar-hint {
    display: none;
  }
}
</style>
