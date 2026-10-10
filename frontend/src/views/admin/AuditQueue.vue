<template>
  <div class="admin-page">
    <h3>审核队列（静态演示，阶段四接入 GET /audit/tasks）</h3>
    <el-table :data="rows" border>
      <el-table-column prop="priority" label="优先级" width="90" />
      <el-table-column prop="displayName" label="匿名昵称" width="150" />
      <el-table-column prop="preview" label="内容预览" />
      <el-table-column prop="status" label="状态" width="100" />
    </el-table>
  </div>
</template>

<script setup>
const rows = [
  { priority: 'urgent', displayName: '今晚的橘猫', preview: '（演示数据）马上要考试了……', status: '待处理' },
  { priority: 'high', displayName: '热心的玻璃杯', preview: '（演示数据）有人知道图书馆几点闭馆吗？', status: '待处理' },
]
</script>
