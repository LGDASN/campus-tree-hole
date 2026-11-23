<template>
  <div class="auth-page">
    <div class="auth-brand">
      <h1 class="auth-title">注册</h1>
    </div>
    <div class="auth-card">
      <el-form :model="form" label-position="top" size="large" @submit.prevent="handleSubmit">
        <el-form-item label="手机号">
          <el-input v-model.trim="form.phone" placeholder="11 位手机号" maxlength="11" clearable />
        </el-form-item>
        <el-form-item label="密码">
          <el-input v-model="form.password" type="password" show-password placeholder="8-20 位，须含字母和数字" />
        </el-form-item>
        <el-form-item label="学校">
          <el-select v-model="form.schoolId" placeholder="选择你的学校" :loading="schoolsLoading" style="width: 100%">
            <el-option v-for="s in schools" :key="s.id" :value="s.id" :label="s.name" />
          </el-select>
          <p v-if="schoolsError" class="school-error">
            学校列表加载失败（后端未启动时最常见）
            <el-button class="tap-target" link type="primary" size="small" @click="loadSchools">重试</el-button>
          </p>
        </el-form-item>
        <el-form-item>
          <el-checkbox v-model="form.agreed">
            我已阅读并同意
            <router-link to="/agreement" class="agreement-link">《社区公约》与《隐私政策》</router-link>
          </el-checkbox>
        </el-form-item>
        <el-button class="auth-submit tap-target" type="primary" :loading="submitting" @click="handleSubmit">
          注册
        </el-button>
      </el-form>
    </div>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { register } from '@/api/auth'
import { getSchools } from '@/api/school'
import { useUserStore } from '@/stores/user'
import { validateRegisterForm } from './registerRules'

const router = useRouter()
const userStore = useUserStore()
// 公约勾选不得默认勾选（BR-004）：agreed 初始值必须为 false
const form = reactive({ phone: '', password: '', schoolId: null, agreed: false })
const schools = ref([])
const schoolsLoading = ref(true)
const schoolsError = ref(false)
const submitting = ref(false)

// 学校列表是注册页的**前置依赖**（学校是必填项，FR-ACC-003）。
// 必须显式 catch：后端未启动时正是联调的第一步，旧版只有 finally 会导致
// "下拉框空的 + 控制台一条未捕获的 Promise 拒绝 + 页面没说为什么"。
async function loadSchools() {
  schoolsLoading.value = true
  schoolsError.value = false
  try {
    schools.value = await getSchools() // [{id, name}]，公开接口（3.12.1）
  } catch {
    // request 层已 toast 网络/后端错误；这里补页内重试入口
    schools.value = []
    schoolsError.value = true
  } finally {
    schoolsLoading.value = false
  }
}

onMounted(loadSchools)

async function handleSubmit() {
  const errors = validateRegisterForm(form)
  if (Object.keys(errors).length) {
    ElMessage.warning(Object.values(errors)[0])
    return
  }
  const school = schools.value.find((s) => s.id === form.schoolId)
  submitting.value = true
  try {
    // 注册契约（3.1.1）：school 为学校名称字符串；成功即返回 token 完成登录
    const data = await register({ phone: form.phone, password: form.password, school: school.name, agreed: true })
    userStore.setLogin(data)
    ElMessage.success('注册成功')
    router.push('/home')
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.auth-page {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 32px 24px;
}

.auth-brand {
  text-align: center;
  margin-bottom: 28px;
}

.auth-title {
  font-size: 26px;
  font-weight: 700;
  letter-spacing: 2px;
  margin: 0;
}

.auth-card {
  width: 100%;
  max-width: 380px;
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 24px 20px;
}

.auth-submit {
  width: 100%;
  background: var(--gradient);
  border: none;
  font-weight: 600;
  letter-spacing: 2px;
}

.agreement-link {
  color: var(--accent);
}

.school-error {
  margin: 6px 0 0;
  font-size: 12px;
  color: var(--text-3);
}
</style>
