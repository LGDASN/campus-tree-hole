<template>
  <div class="content">
    <h3 class="page-title">社区公约与隐私政策</h3>
    <div class="agreement-card">
      <el-alert type="warning" :closable="false" show-icon
        title="重要告知：本平台前台对他人匿名，但平台后台保留真实身份关联（BR-003）。" />
      <p>（完整公约与隐私政策文案在阶段二补充，此处为骨架占位。）</p>
    </div>
  </div>
</template>

<style scoped>
.agreement-card {
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 20px;
  margin-top: 12px;
}

.agreement-card p {
  color: var(--text-2);
  line-height: 1.8;
}
</style>
