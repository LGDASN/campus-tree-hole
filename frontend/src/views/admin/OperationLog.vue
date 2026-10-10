<template>
  <div class="admin-page">
    <h3>操作日志</h3>
    <div class="empty-panel">
      <el-empty description="操作日志骨架已就位：按操作人/类型/目标筛选 + 前后快照，阶段四接入 /admin/operation-logs" />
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
