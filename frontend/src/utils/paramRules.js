// 系统参数校验与提交构造(契约 3.11.5)
export function validateLimit(v) {
  if (v == null || v === '') return []
  const n = Number(v)
  if (!Number.isFinite(n) || n < 1 || n > 1000) return ['限流值须在 1-1000 之间']
  return []
}

export function validateParams({ ttlOptions, defaultTtl }) {
  const errors = []
  if (ttlOptions != null) {
    if (!ttlOptions.includes(0)) errors.push('TTL 档位必须包含 0(永久)')
    if (new Set(ttlOptions).size !== ttlOptions.length) errors.push('TTL 档位不能重复')
    if (ttlOptions.length > 5) errors.push('TTL 档位最多 5 个')
    if (defaultTtl != null && !ttlOptions.includes(defaultTtl)) errors.push('默认 TTL 必须属于 TTL 档位')
  }
  return errors
}

// 部分更新语义:只提交与初始快照不同的字段(未改项绝不提交,避免覆盖他处改动)
function stable(v) {
  return JSON.stringify(v)
}

export function buildParamsPayload(form, initial) {
  const payload = {}
  for (const key of Object.keys(form)) {
    if (stable(form[key]) !== stable(initial[key])) payload[key] = form[key]
  }
  return payload
}
