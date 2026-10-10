<template>
  <div class="content">
    <h3 class="page-title">树洞详情</h3>
    <div class="detail-card">
      <el-empty description="详情页骨架已就位：正文/图片九宫格/评论区/互动按钮/举报入口，阶段三接入 GET /posts/{id}" />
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
