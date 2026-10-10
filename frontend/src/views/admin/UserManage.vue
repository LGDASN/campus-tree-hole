<template>
  <div class="admin-page">
    <h3>用户管理</h3>
    <div class="empty-panel">
      <el-empty description="用户管理骨架已就位：用户列表 + 禁言/封禁/解禁，阶段五接入 /admin/users" />
    </div>
  </div>
</template>

<style scoped>
.empty-panel {
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  padding: 8px;
  margin-top: 4px;
}

.empty-panel :deep(.el-empty__description p) {
  color: var(--text-3);
}
</style>
