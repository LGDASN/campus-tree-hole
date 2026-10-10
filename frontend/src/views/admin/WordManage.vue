<template>
  <div class="admin-page">
    <h3>敏感词管理</h3>
    <div class="empty-panel">
      <el-empty description="敏感词管理骨架已就位：增删改查 + 正则测试区（含 normalizedText 展示），阶段四接入 /words" />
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
