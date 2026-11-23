<template>
  <div class="school-manage">
    <div class="toolbar">
      <el-button type="primary" class="tap-target" @click="createVisible = true">新增学校</el-button>
      <span class="toolbar-hint">停用后新用户将无法选择该校，存量用户不受影响</span>
    </div>

    <!-- 阶段六 2.3:加载失败给重试入口,避免误显示「暂无数据」 -->
    <div v-if="loadFailed" class="list-failed">
      <p class="failed-text">加载失败，请检查网络后重试</p>
      <el-button class="tap-target" type="primary" @click="load">重试</el-button>
    </div>
    <el-table v-else v-loading="loading" :data="list" class="school-table">
      <el-table-column prop="id" label="ID" width="88" class-name="col-id" />
      <el-table-column prop="name" label="学校名称" min-width="160" />
      <el-table-column label="状态" width="110">
        <template #default="{ row }">
          <el-tag :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? '启用中' : '已停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="userCount" label="用户数" width="90" />
      <el-table-column prop="postCount" label="帖子数" width="90" />
      <el-table-column label="启用 / 停用" width="110">
        <template #default="{ row }">
          <el-switch :model-value="row.enabled" @click="toggleStatus(row)" />
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="createVisible" title="新增学校" width="420px">
      <el-form label-position="top">
        <el-form-item label="学校名称">
          <el-input v-model.trim="createForm.name" placeholder="1-128 字符" maxlength="128" />
        </el-form-item>
        <el-form-item label="操作理由">
          <el-input
            v-model.trim="createForm.reason"
            type="textarea"
            :rows="2"
            maxlength="500"
            placeholder="操作理由会写入操作日志"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="submitCreate">新增</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { createSchool, getAdminSchools, updateSchoolStatus } from '@/api/school'

const list = ref([])
const loading = ref(true)
const loadFailed = ref(false)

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

// —— 新增（3.12.3：name + reason 均必填） ——
const createVisible = ref(false)
const createForm = reactive({ name: '', reason: '' })
const creating = ref(false)

async function submitCreate() {
  if (!createForm.name.trim() || !createForm.reason.trim()) {
    ElMessage.warning('学校名称与操作理由均为必填')
    return
  }
  creating.value = true
  try {
    await createSchool({ name: createForm.name.trim(), reason: createForm.reason.trim() })
    ElMessage.success('已新增学校')
    createVisible.value = false
    createForm.name = ''
    createForm.reason = ''
    await load()
  } finally {
    creating.value = false
  }
}

// —— 启用 / 停用（3.12.4：reason 必填 + 二次确认） ——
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
    await updateSchoolStatus(row.id, { enabled: next, reason })
    ElMessage.success(`已${actionName}`)
    await load()
  } catch (e) {
    if (e === 'cancel' || e === 'close') return
    // 其余错误（如 10001 停用最后一所）由 request 层 toast 后端 message，此处不重复提示
  }
}
</script>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
}

.toolbar-hint {
  font-size: 12px;
  color: var(--text-3);
}

.school-table {
  background: var(--surface);
  border-radius: var(--radius-lg);
  overflow: hidden;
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
</style>
