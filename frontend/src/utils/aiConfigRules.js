// AI 配置校验(契约 3.10.4 各字段上下界)
const FIELD_KEYS = [
  'auditEnabled',
  'auditThreshold',
  'auditTimeoutMs',
  'autoBlockEnabled',
  'autoBlockThreshold',
  'replyEnabled',
  'replyTimeoutMs',
  'replyDailyLimit',
  'fallbackTemplates',
]

export function validateAiConfig({
  auditThreshold,
  autoBlockEnabled,
  autoBlockThreshold,
  auditTimeoutMs,
  replyTimeoutMs,
  replyDailyLimit,
  fallbackTemplates,
}) {
  const errors = []
  if (auditThreshold != null && (auditThreshold < 0.1 || auditThreshold > 1.0)) {
    errors.push('人工审核阈值须在 0.1-1.0 之间')
  }
  if (autoBlockThreshold != null && (autoBlockThreshold < 0.1 || autoBlockThreshold > 1.0)) {
    errors.push('自动处置阈值须在 0.1-1.0 之间')
  }
  // ⭐ 两档阈值分别表示「可疑、请人看」与「严重到不能等」，自动处置门槛不能更低
  if (
    autoBlockEnabled !== false &&
    autoBlockThreshold != null &&
    auditThreshold != null &&
    Number(autoBlockThreshold) < Number(auditThreshold)
  ) {
    errors.push('自动处置阈值不能低于人工审核阈值')
  }
  if (auditTimeoutMs != null && (auditTimeoutMs < 1000 || auditTimeoutMs > 10000)) {
    errors.push('识别超时须在 1000-10000ms 之间')
  }
  if (replyTimeoutMs != null && (replyTimeoutMs < 1000 || replyTimeoutMs > 15000)) {
    errors.push('回复超时须在 1000-15000ms 之间')
  }
  if (replyDailyLimit != null && (replyDailyLimit < 0 || replyDailyLimit > 10000)) {
    errors.push('日限额须在 0-10000 之间')
  }
  if (fallbackTemplates != null) {
    if (fallbackTemplates.length > 5) errors.push('模板最多 5 条')
    if (fallbackTemplates.some((t) => (t || '').length > 100)) errors.push('每条模板不超过 100 字')
  }
  return errors
}

/** 只提交与初始快照不同的字段（后端是部分更新语义，未改项不该被回写） */
export function buildAiConfigPayload(form, initial) {
  const payload = {}
  if (!form || !initial) return payload
  for (const key of FIELD_KEYS) {
    if (JSON.stringify(form[key]) !== JSON.stringify(initial[key])) {
      payload[key] = form[key]
    }
  }
  return payload
}

/** 未保存改动项数（页面底部提示用） */
export function countAiConfigChanges(form, initial) {
  return Object.keys(buildAiConfigPayload(form, initial)).length
}
