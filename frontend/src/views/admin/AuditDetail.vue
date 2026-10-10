<template>
  <div class="admin-page">
    <h3>任务处置</h3>
    <div class="empty-panel">
      <el-empty description="处置页骨架已就位：完整内容 + AI 识别结果 + 历史举报 + 处置四选一，阶段四接入 GET/POST /audit/tasks/{id}" />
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
