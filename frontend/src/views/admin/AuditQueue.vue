<template>
  <div class="admin-page">
    <h3>审核队列（静态演示，阶段四接入 GET /audit/tasks）</h3>
    <div class="table-panel">
      <el-table :data="rows" border>
        <el-table-column prop="priority" label="优先级" width="90" />
        <el-table-column prop="displayName" label="匿名昵称" width="150" />
        <el-table-column prop="preview" label="内容预览" />
        <el-table-column prop="status" label="状态" width="100" />
      </el-table>
    </div>
  </div>
</template>

<script setup>
const rows = [
  { priority: 'urgent', displayName: '今晚的橘猫', preview: '（演示数据）马上要考试了……', status: '待处理' },
  { priority: 'high', displayName: '热心的玻璃杯', preview: '（演示数据）有人知道图书馆几点闭馆吗？', status: '待处理' },
]
</script>

<style scoped>
.table-panel {
  background: var(--surface);
  -webkit-backdrop-filter: blur(var(--glass-blur));
  backdrop-filter: blur(var(--glass-blur));
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  padding: 8px;
  margin-top: 4px;
}

.table-panel :deep(.el-table) {
  --el-table-bg-color: transparent;
  --el-table-tr-bg-color: transparent;
  --el-table-header-bg-color: var(--tag-bg);
  --el-table-border-color: var(--border);
  --el-table-text-color: var(--text-1);
  --el-table-header-text-color: var(--text-2);
}
</style>
