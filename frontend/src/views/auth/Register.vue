<template>
  <div class="auth-page">
    <h1 class="auth-title">注册</h1>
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
          <router-link to="/agreement" style="color: #409eff">《社区公约》与《隐私政策》</router-link>
        </el-checkbox>
      </el-form-item>
      <el-button class="auth-submit tap-target" type="primary" disabled>注册（阶段二接入）</el-button>
    </el-form>
  </div>
</template>

<script setup>
import { reactive } from 'vue'

// 公约勾选不得默认勾选（BR-004）：agreed 初始值必须为 false
const form = reactive({ phone: '', password: '', school: '', agreed: false })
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
  margin-bottom: 24px;
}

.auth-submit {
  width: 100%;
}
</style>
