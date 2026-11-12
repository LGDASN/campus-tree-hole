<template>
  <div class="ai-reply">
    <p class="ai-content">{{ reply.content }}</p>
    <!-- FR-AI-005(法定义务):必须渲染 aiDisclosureText;空值兜底,宁可重复也不漏标 -->
    <span class="ai-badge">{{ reply.aiDisclosureText || '本回复由 AI 生成' }}</span>
  </div>
</template>

<script setup>
// 契约 3.4.5 内嵌 aiReply:{content, isAiGenerated, aiDisclosureText}
// isAiGenerated 与 aiDisclosureText 由后端保证不可为空;前端兜底仅为防御
defineProps({
  reply: { type: Object, required: true },
})
</script>

<style scoped>
.ai-reply {
  margin-bottom: 16px;
  padding: 12px 14px;
  border-radius: var(--radius-md);
  background: var(--tag-bg);
  border: 1px dashed var(--border-strong);
}

.ai-content {
  margin: 0;
  font-size: 14px;
  line-height: 1.7;
  color: var(--text-1);
}

.ai-badge {
  display: inline-block;
  margin-top: 8px;
  font-size: 11px;
  color: var(--text-3);
  border: 1px solid var(--border-strong);
  border-radius: 999px;
  padding: 2px 10px;
}
</style>
