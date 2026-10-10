<template>
  <div class="admin-page">
    <h3>AI 配置</h3>
    <div class="empty-panel">
      <el-empty description="AI 配置骨架已就位：开关/阈值/模板，阶段五接入 /ai/config" />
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
