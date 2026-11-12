// AI 配置校验(契约 3.10.4 各字段上下界)
export function validateAiConfig({ auditThreshold, auditTimeoutMs, replyTimeoutMs, replyDailyLimit, fallbackTemplates }) {
  const errors = []
  if (auditThreshold != null && (auditThreshold < 0.1 || auditThreshold > 1.0)) errors.push('阈值须在 0.1-1.0 之间')
  if (auditTimeoutMs != null && (auditTimeoutMs < 1000 || auditTimeoutMs > 10000)) errors.push('识别超时须在 1000-10000ms 之间')
  if (replyTimeoutMs != null && (replyTimeoutMs < 1000 || replyTimeoutMs > 15000)) errors.push('回复超时须在 1000-15000ms 之间')
  if (replyDailyLimit != null && (replyDailyLimit < 0 || replyDailyLimit > 10000)) errors.push('日限额须在 0-10000 之间')
  if (fallbackTemplates != null) {
    if (fallbackTemplates.length > 5) errors.push('模板最多 5 条')
    if (fallbackTemplates.some((t) => (t || '').length > 100)) errors.push('每条模板不超过 100 字')
  }
  return errors
}
