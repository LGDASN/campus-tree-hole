<template>
  <div class="auth-page">
    <h1 class="auth-title">校园树洞</h1>
    <p class="auth-subtitle">一个可以放心说话的地方</p>
    <el-form ref="formRef" :model="form" :rules="rules" size="large" @submit.prevent="handleSubmit">
      <el-form-item prop="phone">
        <el-input v-model.trim="form.phone" placeholder="手机号" maxlength="32" clearable />
      </el-form-item>
      <el-form-item prop="password">
        <el-input
          v-model="form.password"
          type="password"
          placeholder="密码"
          show-password
          @keyup.enter="handleSubmit"
        />
      </el-form-item>
      <el-button class="auth-submit tap-target" type="primary" :loading="loading" @click="handleSubmit">
        登录
      </el-button>
    </el-form>
    <div class="auth-links">
      <router-link to="/register">没有账号？去注册</router-link>
      <router-link to="/agreement">社区公约与隐私政策</router-link>
    </div>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { login as loginApi } from '@/api/auth'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const formRef = ref(null)
const loading = ref(false)
const form = reactive({ phone: '', password: '' })

// 登录接口刻意不校验手机号格式（接口文档 3.1.2 防账号枚举），前端同样只做非空校验
const rules = {
  phone: [{ required: true, message: '请输入手机号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
}

async function handleSubmit() {
  if (loading.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  loading.value = true
  try {
    const data = await loginApi({ phone: form.phone, password: form.password })
    userStore.setLogin(data)
    // redirect 参数优先（守卫带过来的原目标页）
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : ''
    router.replace(redirect || (data.role === 'user' ? '/home' : '/admin/audit'))
  } catch (e) {
    // 错误 toast 已由 request.js 统一处理（直读后端 message，NFR-U-004）
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.auth-page {
  max-width: 360px;
  margin: 0 auto;
  padding: 48px 24px;
}

.auth-title {
  text-align: center;
  font-size: 24px;
}

.auth-subtitle {
  text-align: center;
  color: #909399;
  margin-bottom: 32px;
}

.auth-submit {
  width: 100%;
}

.auth-links {
  display: flex;
  justify-content: space-between;
  margin-top: 16px;
  font-size: 13px;
  color: #409eff;
}
</style>
