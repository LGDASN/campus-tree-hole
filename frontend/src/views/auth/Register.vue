<template>
  <div class="auth-page">
    <div class="auth-brand">
      <h1 class="auth-title">注册</h1>
    </div>
    <div class="auth-card">
      <el-form :model="form" label-position="top" size="large">
        <el-form-item label="手机号">
          <el-input v-model.trim="form.phone" placeholder="11 位手机号" maxlength="11" clearable />
        </el-form-item>
        <el-form-item label="密码">
          <el-input v-model="form.password" type="password" show-password placeholder="8-20 位，须含字母和数字" />
        </el-form-item>
        <el-form-item label="学校">
          <el-select v-model="form.school" placeholder="选择你的学校（阶段二接入 GET /schools）" disabled style="width: 100%" />
        </el-form-item>
        <el-form-item>
          <el-checkbox v-model="form.agreed">
            我已阅读并同意
            <router-link to="/agreement" class="agreement-link">《社区公约》与《隐私政策》</router-link>
          </el-checkbox>
        </el-form-item>
        <el-button class="auth-submit tap-target" type="primary" disabled>注册（阶段二接入）</el-button>
      </el-form>
    </div>
  </div>
</template>

<script setup>
import { reactive } from 'vue'

// 公约勾选不得默认勾选（BR-004）：agreed 初始值必须为 false
const form = reactive({ phone: '', password: '', school: '', agreed: false })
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
</style>
