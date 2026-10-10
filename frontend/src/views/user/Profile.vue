<template>
  <div class="content">
    <h3 class="page-title">个人中心</h3>
    <div class="detail-card">
      <el-empty description="个人中心骨架已就位：资料 + 三类计数 + 手机号脱敏展示，阶段二接入 GET /user/me" />
    </div>
  </div>
</template>

<style scoped>
.detail-card {
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  box-shadow: inset 0 1px 0 var(--ring), var(--shadow-card);
  border-radius: var(--radius-lg);
  padding: 20px;
  margin-top: 12px;
}

.detail-card :deep(.el-empty__description p) {
  color: var(--text-3);
}
</style>
