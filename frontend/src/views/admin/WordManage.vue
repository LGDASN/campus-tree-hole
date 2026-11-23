<template>
  <div class="word-manage">
    <!-- 筛选 + 新增 -->
    <div class="toolbar">
      <el-input v-model.trim="filters.keyword" placeholder="词条关键词" clearable class="toolbar-item" style="width: 160px" @keyup.enter="reload" @clear="reload" />
      <el-select v-model="filters.category" class="toolbar-item" style="width: 120px" placeholder="全部分类" @change="reload">
        <el-option value="" label="全部分类" />
        <el-option v-for="(name, code) in categoryNames" :key="code" :value="code" :label="name" />
      </el-select>
      <el-select v-model="filters.action" class="toolbar-item" style="width: 120px" placeholder="全部动作" @change="reload">
        <el-option value="" label="全部动作" />
        <el-option value="log" label="log 记录" />
        <el-option value="replace" label="replace 打码" />
        <el-option value="intercept" label="intercept 拦截" />
        <el-option value="reject" label="reject 拒绝" />
      </el-select>
      <!-- 阶段四 deferred 收口:启用状态筛选(契约 GET /words 支持 enabled 参数) -->
      <el-select v-model="filters.enabled" class="toolbar-item" style="width: 110px" placeholder="全部状态" @change="reload">
        <el-option value="" label="全部状态" />
        <el-option value="true" label="启用" />
        <el-option value="false" label="停用" />
      </el-select>
      <el-button type="primary" class="tap-target" @click="openCreate">新增词条</el-button>
    </div>

    <!-- 阶段六 2.3:加载失败给重试入口,避免误显示「暂无数据」 -->
    <div v-if="loadFailed" class="list-failed">
      <p class="failed-text">加载失败，请检查网络后重试</p>
      <el-button class="tap-target" type="primary" @click="load">重试</el-button>
    </div>
    <template v-else>
      <el-table v-loading="loading" :data="list" class="word-table">
        <el-table-column prop="word" label="词条" min-width="140" show-overflow-tooltip />
        <el-table-column prop="matchType" label="匹配方式" width="100" />
        <el-table-column label="分类" width="90">
          <template #default="{ row }">{{ categoryNames[row.category] || row.category }}</template>
        </el-table-column>
        <el-table-column label="动作" width="120">
          <template #default="{ row }">
            <el-tag size="small" :type="actionMeta[row.action] || 'info'">{{ row.action }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="启用" width="80">
          <template #default="{ row }">
            <el-switch :model-value="row.enabled" @change="(v) => toggleEnabled(row, v)" />
          </template>
        </el-table-column>
        <el-table-column prop="hitCount" label="命中数" width="90" />
        <el-table-column prop="remark" label="备注" min-width="120" show-overflow-tooltip />
        <el-table-column label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <el-button text size="small" @click="openEdit(row)">编辑</el-button>
            <el-button text size="small" type="danger" @click="confirmDelete(row)">删除</el-button>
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

    <!-- 正则测试区(契约 3.9.5:必须展示 normalizedText) -->
    <div class="section-card test-area">
      <div class="card-head">
        <span class="card-title">词条匹配测试</span>
        <span class="card-sub">验证词库效果与变体规则，只读不落库</span>
      </div>
      <el-input v-model="testText" type="textarea" :rows="2" maxlength="2000" placeholder="输入测试文本，如:傻*子 加 微信" />
      <el-button class="tap-target test-btn" type="primary" :loading="testing" @click="runTest">测试</el-button>

      <div v-if="testResult" class="test-result">
        <p class="result-line"><span class="result-label">归一化文本:</span>{{ testResult.normalizedText }}</p>
        <p class="result-line">
          <span class="result-label">最终动作:</span>
          <el-tag size="small" :type="actionMeta[testResult.finalAction] || 'info'">{{ testResult.finalAction || '未命中' }}</el-tag>
          <span class="card-sub">耗时 {{ testResult.costMs }}ms</span>
        </p>
        <el-table v-if="testResult.matches && testResult.matches.length" :data="testResult.matches" size="small" class="match-table">
          <el-table-column prop="word" label="命中词条" />
          <el-table-column prop="matchedForm" label="命中形式" />
          <el-table-column prop="category" label="分类" width="90" />
          <el-table-column prop="action" label="动作" width="100" />
        </el-table>
        <p v-else class="no-match">未命中任何词条</p>
      </div>
    </div>

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="editing ? '编辑词条' : '新增词条'" width="440px">
      <el-form label-position="top">
        <el-form-item label="词条内容">
          <el-input v-model.trim="form.word" :maxlength="128" :placeholder="form.matchType === 'regex' ? '正则表达式' : '词条内容'" />
        </el-form-item>
        <el-form-item label="匹配方式">
          <el-radio-group v-model="form.matchType">
            <el-radio-button value="exact">精确</el-radio-button>
            <el-radio-button value="contains">包含</el-radio-button>
            <el-radio-button value="regex">正则</el-radio-button>
          </el-radio-group>
          <p v-if="form.matchType === 'regex'" class="form-hint">正则由后端编译校验，非法会报错且不入库</p>
        </el-form-item>
        <el-form-item label="分类">
          <el-select v-model="form.category" style="width: 100%">
            <el-option v-for="(name, code) in categoryNames" :key="code" :value="code" :label="name" />
          </el-select>
        </el-form-item>
        <el-form-item label="命中动作">
          <el-radio-group v-model="form.action">
            <el-radio-button value="log">记录</el-radio-button>
            <el-radio-button value="replace">打码</el-radio-button>
            <el-radio-button value="intercept">拦截待审</el-radio-button>
            <el-radio-button value="reject">拒绝</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model.trim="form.remark" :maxlength="255" placeholder="为什么加这个词(建议填写)" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { createWord, deleteWord, getWords, testWord, updateWord } from '@/api/word'
import { validateWordForm } from '@/utils/wordRules'

const categoryNames = { politics: '涉政', porn: '色情', abuse: '辱骂', ad: '广告', privacy: '隐私', self_harm: '自伤', other: '其他' }
const actionMeta = { log: 'info', replace: 'primary', intercept: 'warning', reject: 'danger' }

const list = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
const loadFailed = ref(false)
const filters = reactive({ keyword: '', category: '', action: '', enabled: '' })

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    const d = await getWords({
      keyword: filters.keyword || undefined,
      category: filters.category || undefined,
      action: filters.action || undefined,
      enabled: filters.enabled === '' ? undefined : filters.enabled === 'true',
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

// —— 新增/编辑 ——
const dialogVisible = ref(false)
const editing = ref(null)
const saving = ref(false)
const form = reactive({ word: '', matchType: 'contains', category: 'ad', action: 'replace', remark: '' })

function openCreate() {
  editing.value = null
  Object.assign(form, { word: '', matchType: 'contains', category: 'ad', action: 'replace', remark: '' })
  dialogVisible.value = true
}

function openEdit(row) {
  editing.value = row
  Object.assign(form, { word: row.word, matchType: row.matchType, category: row.category, action: row.action, remark: row.remark || '' })
  dialogVisible.value = true
}

async function submitForm() {
  const errors = validateWordForm(form)
  if (Object.keys(errors).length) {
    ElMessage.warning(Object.values(errors)[0])
    return
  }
  saving.value = true
  try {
    if (editing.value) {
      const res = await updateWord(editing.value.wordId, { word: form.word, matchType: form.matchType, category: form.category, action: form.action, remark: form.remark })
      ElMessage.success(`已更新，词库热更新 ${res.reloaded ? `成功(${res.reloadCostMs}ms)` : '失败(下次重试)'}`)
    } else {
      const res = await createWord({ word: form.word, matchType: form.matchType, category: form.category, action: form.action, enabled: true, remark: form.remark })
      ElMessage.success(`已新增，词库热更新 ${res.reloaded ? `成功(${res.reloadCostMs}ms)` : '失败(下次重试)'}`)
    }
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

// —— 启用开关 / 删除 ——
async function toggleEnabled(row, v) {
  await updateWord(row.wordId, { enabled: v })
  row.enabled = v
  ElMessage.success(v ? '已启用' : '已停用')
}

async function confirmDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除「${row.word}」？该词累计命中 ${row.hitCount} 次，删除后不可恢复。`,
      '删除词条',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
    await deleteWord(row.wordId)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    if (e === 'cancel' || e === 'close') return
  }
}

// —— 正则测试区(契约 3.9.5:normalizedText 必须展示) ——
const testText = ref('')
const testing = ref(false)
const testResult = ref(null)

async function runTest() {
  if (!testText.value.trim()) {
    ElMessage.warning('请输入测试文本')
    return
  }
  testing.value = true
  try {
    testResult.value = await testWord(testText.value.trim())
  } finally {
    testing.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.toolbar {
  display: flex;
  gap: 10px;
  margin-bottom: 14px;
  flex-wrap: wrap; /* 阶段六 2.2:375px 下三个筛选+输入+按钮不溢出 */
}

.word-table {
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

.section-card {
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 16px;
  margin-top: 16px;
}

.card-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 10px;
}

.card-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-1);
}

.card-sub {
  color: var(--text-3);
  font-size: 12px;
}

.test-btn {
  margin-top: 10px;
}

.test-result {
  margin-top: 14px;
  padding: 12px;
  background: var(--tag-bg);
  border-radius: var(--radius-md);
}

.result-line {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 6px 0;
  font-size: 14px;
  color: var(--text-1);
  flex-wrap: wrap;
}

.result-label {
  color: var(--text-3);
  font-size: 13px;
}

.match-table {
  margin-top: 10px;
}

.no-match {
  color: var(--text-3);
  font-size: 13px;
}

.form-hint {
  margin: 6px 0 0;
  font-size: 12px;
  color: var(--text-3);
}
</style>
