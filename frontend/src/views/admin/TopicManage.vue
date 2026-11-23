<template>
  <div class="topic-page">
    <!-- 页头：标题 + 说明 + 主操作（右对齐） -->
    <header class="page-head">
      <div class="head-text">
        <h1 class="page-title">话题管理</h1>
        <p class="page-desc">
          话题是首页右栏的展示分组。绑定情绪标签后会自动统计该标签下的帖子；
          <span class="desc-em">仍有帖子的话题只能隐藏，不能删除。</span>
        </p>
      </div>
      <el-button class="btn-primary" @click="openCreate">新建话题</el-button>
    </header>

    <!-- 列表卡片 -->
    <section v-loading="loading" class="card">
      <div v-if="loadFailed" class="state-box">
        <p class="state-text">加载失败，请检查网络后重试</p>
        <el-button class="btn-ghost" @click="load">重试</el-button>
      </div>

      <el-table
        v-else
        :data="topics"
        class="topic-table"
        :row-style="{ height: '64px' }"
        :header-row-style="{ height: '46px' }"
      >
        <el-table-column label="话题" min-width="180">
          <template #default="{ row }">
            <div class="cell-topic">
              <span class="topic-name">{{ row.name }}</span>
              <span class="topic-code">{{ row.code }}</span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="绑定标签" width="120">
          <template #default="{ row }">
            <span v-if="row.emotionTag" class="chip chip-blue">{{ emotionLabel(row.emotionTag) }}</span>
            <span v-else class="text-muted">纯展示</span>
          </template>
        </el-table-column>

        <el-table-column prop="sortOrder" label="排序" width="80" align="center">
          <template #default="{ row }">
            <span class="num-muted">{{ row.sortOrder }}</span>
          </template>
        </el-table-column>

        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <span class="chip" :class="row.enabled ? 'chip-green' : 'chip-grey'">
              {{ row.enabled ? '展示中' : '已隐藏' }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="帖子数" width="180">
          <template #default="{ row }">
            <span class="num-strong" :class="{ 'num-warn': row.totalPosts > 0 }">{{ row.totalPosts }}</span>
            <span class="num-unit">条</span>
            <span class="num-sub">近 7 天 {{ row.recentPosts }}</span>
          </template>
        </el-table-column>

        <el-table-column label="操作" width="180" align="right">
          <template #default="{ row }">
            <button class="link-btn" @click="openEdit(row)">编辑</button>
            <button class="link-btn" @click="toggleEnabled(row)">{{ row.enabled ? '隐藏' : '展示' }}</button>
            <button
              class="link-btn link-danger"
              :disabled="row.totalPosts > 0"
              :title="row.totalPosts > 0 ? `该话题下仍有 ${row.totalPosts} 条帖子，请改为隐藏` : '删除话题'"
              @click="remove(row)"
            >
              删除
            </button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <!-- 新建 / 编辑 -->
    <el-dialog v-model="dialogVisible" :title="editing ? '编辑话题' : '新建话题'" width="480px" class="topic-dialog">
      <el-form label-position="top">
        <el-form-item label="话题编码">
          <el-input v-model.trim="form.code" :disabled="editing" placeholder="小写字母 / 数字 / _ / -，2-32 位" />
          <p class="field-tip">{{ editing ? '编码创建后不可修改' : '作为话题的唯一标识，创建后不可修改' }}</p>
        </el-form-item>
        <el-form-item label="话题名称">
          <el-input v-model.trim="form.name" maxlength="32" show-word-limit placeholder="展示给用户看的话题名" />
        </el-form-item>
        <el-form-item label="绑定情绪标签">
          <el-select v-model="form.emotionTag" clearable placeholder="不绑定 = 纯展示话题" style="width: 100%">
            <el-option v-for="tag in emotionTags" :key="tag.value" :value="tag.value" :label="tag.label" />
          </el-select>
          <p class="field-tip">绑定后，该话题的帖子数 = 该标签下的帖子数；不绑定则计数恒为 0</p>
        </el-form-item>
        <div class="form-row">
          <el-form-item label="排序权重">
            <el-input-number v-model="form.sortOrder" :min="0" :max="9999" controls-position="right" />
          </el-form-item>
          <el-form-item label="用户端展示">
            <el-switch v-model="form.enabled" />
          </el-form-item>
        </div>
        <p class="field-tip">排序权重越大越靠前；隐藏后数据保留，可随时恢复展示。</p>
      </el-form>
      <template #footer>
        <el-button class="btn-ghost" @click="dialogVisible = false">取消</el-button>
        <el-button class="btn-primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { createAdminTopic, deleteAdminTopic, getAdminTopics, updateAdminTopic } from '@/api/admin'
import { emotionTags, labelOf } from '@/stores/dict'

const topics = ref([])
const loading = ref(true)
const loadFailed = ref(false)
const dialogVisible = ref(false)
const editing = ref(null)
const saving = ref(false)
const form = ref(emptyForm())

function emptyForm() {
  return { code: '', name: '', emotionTag: '', sortOrder: 0, enabled: true }
}

function emotionLabel(tag) {
  return labelOf(emotionTags, tag) || tag
}

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    topics.value = await getAdminTopics()
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editing.value = null
  form.value = emptyForm()
  dialogVisible.value = true
}

function openEdit(row) {
  editing.value = row
  form.value = {
    code: row.code,
    name: row.name,
    emotionTag: row.emotionTag || '',
    sortOrder: row.sortOrder ?? 0,
    enabled: row.enabled,
  }
  dialogVisible.value = true
}

async function save() {
  if (!editing.value && !/^[a-z0-9_-]{2,32}$/.test(form.value.code)) {
    ElMessage.warning('编码需为 2-32 位小写字母、数字、下划线或连字符')
    return
  }
  if (!form.value.name.trim()) {
    ElMessage.warning('请填写话题名称')
    return
  }
  saving.value = true
  try {
    const payload = {
      name: form.value.name,
      emotionTag: form.value.emotionTag || '',
      sortOrder: form.value.sortOrder,
      enabled: form.value.enabled,
    }
    if (editing.value) {
      await updateAdminTopic(editing.value.id, payload)
      ElMessage.success('已保存')
    } else {
      await createAdminTopic({ ...payload, code: form.value.code })
      ElMessage.success('已创建')
    }
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function toggleEnabled(row) {
  try {
    await updateAdminTopic(row.id, { enabled: !row.enabled })
    ElMessage.success(row.enabled ? '已隐藏（用户端不再展示）' : '已恢复展示')
    await load()
  } catch {
    // request 层已提示
  }
}

async function remove(row) {
  // ⭐ 前端先按"是否有帖子"拦一道，减少一次必然失败的请求；
  //    真正的约束在后端（并发下前端状态可能过期），后端仍会返回 10001
  if (row.totalPosts > 0) {
    ElMessage.warning(`该话题下仍有 ${row.totalPosts} 条帖子，不能删除；请改为「隐藏」`)
    return
  }
  try {
    await ElMessageBox.confirm(
      `确定删除话题「${row.name}」吗？删除后不可恢复（如需临时下线请用隐藏）。`,
      '删除话题',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteAdminTopic(row.id)
    ElMessage.success('已删除')
    await load()
  } catch {
    // 后端返回 10001（仍有帖子）时，request 层已 toast 具体原因
  }
}

onMounted(load)
</script>

<style scoped>
/* ===== 设计基调：浅白底、低饱和蓝、卡片、宽松留白 ===== */
.topic-page {
  --ink-1: #1f2733;
  --ink-2: #5a6474;
  --ink-3: #98a2b3;
  --line: #edf0f4;
  --line-soft: #f3f5f8;
  --brand: #4e74d9;
  --brand-hover: #3f63c4;
  --brand-soft: #eef3fc;
  --danger: #d9534f;
  --radius-card: 14px;
  --radius-ctl: 8px;

  max-width: 1180px;
  color: var(--ink-1);
}

/* ===== 页头 ===== */
.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 24px;
  margin-bottom: 18px;
}

.page-title {
  margin: 0;
  font-size: 20px;
  font-weight: 600;
  letter-spacing: 0.2px;
}

.page-desc {
  margin: 6px 0 0;
  font-size: 13px;
  line-height: 1.7;
  color: var(--ink-3);
}

.desc-em {
  color: var(--ink-2);
}

/* ===== 卡片 ===== */
.card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  box-shadow: 0 1px 2px rgba(16, 24, 40, 0.04);
  padding: 4px 8px;
  min-height: 180px;
}

/* ===== 表格：宽松行高 + 柔和分割线 + 淡色 hover ===== */
.topic-table {
  --el-table-border-color: var(--line-soft);
  --el-table-header-bg-color: #fafbfc;
  --el-table-row-hover-bg-color: #f7f9fc;
  background: transparent;
  font-size: 13px;
}

.topic-table :deep(.el-table__inner-wrapper::before) {
  display: none; /* 去掉底部那条硬线 */
}

.topic-table :deep(th.el-table__cell) {
  background: #fafbfc;
  border-bottom: 1px solid var(--line);
  color: var(--ink-3);
  font-weight: 500;
  font-size: 12px;
  letter-spacing: 0.3px;
}

.topic-table :deep(td.el-table__cell) {
  border-bottom: 1px solid var(--line-soft);
  padding: 0 12px;
}

.topic-table :deep(.el-table__row:last-child td.el-table__cell) {
  border-bottom: none;
}

/* 单元格内容 */
.cell-topic {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
}

.topic-name {
  font-size: 14px;
  font-weight: 500;
  color: var(--ink-1);
}

.topic-code {
  font-size: 12px;
  color: var(--ink-3);
  letter-spacing: 0.2px;
}

.num-strong {
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-1);
}

.num-warn {
  color: var(--ink-1);
}

.num-unit {
  margin-left: 2px;
  font-size: 12px;
  color: var(--ink-2);
}

.num-sub {
  margin-left: 8px;
  font-size: 12px;
  color: var(--ink-3);
}

.num-muted {
  font-size: 13px;
  color: var(--ink-2);
}

.text-muted {
  font-size: 12px;
  color: var(--ink-3);
}

/* 状态 / 标签：柔和色块 */
.chip {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 8px;
  border-radius: 6px;
  font-size: 12px;
  line-height: 1;
  white-space: nowrap;
}

.chip-blue {
  color: #3f63c4;
  background: var(--brand-soft);
}

.chip-green {
  color: #2e9e6b;
  background: #eaf7f0;
}

.chip-grey {
  color: #7a8598;
  background: #f3f5f8;
}

/* 操作：文字按钮，hover 才出现底 */
.link-btn {
  padding: 4px 8px;
  margin-left: 2px;
  border: none;
  border-radius: 6px;
  background: transparent;
  font-size: 13px;
  color: var(--brand);
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.link-btn:hover {
  background: var(--brand-soft);
  color: var(--brand-hover);
}

.link-btn:disabled {
  color: #c4cad4;
  cursor: not-allowed;
  background: transparent;
}

.link-danger {
  color: #c9655f;
}

.link-danger:hover {
  background: #fdf0ef;
  color: var(--danger);
}

/* 主 / 次按钮 */
.btn-primary {
  height: 34px;
  padding: 0 16px;
  border: none;
  border-radius: var(--radius-ctl);
  background: var(--brand);
  color: #fff;
  font-size: 13px;
  font-weight: 500;
}

.btn-primary:hover,
.btn-primary:focus {
  background: var(--brand-hover);
  color: #fff;
}

.btn-ghost {
  height: 34px;
  padding: 0 16px;
  border-radius: var(--radius-ctl);
  border: 1px solid var(--line);
  background: #fff;
  color: var(--ink-2);
  font-size: 13px;
}

.btn-ghost:hover {
  border-color: #d8dfe9;
  color: var(--ink-1);
}

/* 空态 / 失败态 */
.state-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  padding: 56px 0;
}

.state-text {
  margin: 0;
  font-size: 13px;
  color: var(--ink-3);
}

/* 弹窗内的排版 */
.topic-dialog :deep(.el-form-item) {
  margin-bottom: 16px;
}

.topic-dialog :deep(.el-form-item__label) {
  padding-bottom: 6px;
  font-size: 12px;
  color: var(--ink-2);
}

.field-tip {
  margin: 6px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--ink-3);
}

.form-row {
  display: flex;
  gap: 24px;
}

.form-row :deep(.el-form-item) {
  margin-bottom: 8px;
}
</style>
