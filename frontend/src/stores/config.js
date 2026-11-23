import { defineStore } from 'pinia'
import { getPublicConfig } from '@/api/config'

/**
 * 公开站点配置（TTL 档位 / 默认值）。
 *
 * ⭐ 为什么要有这层缓存：TtlPicker 与发布页都要读同一份配置，
 * 两个组件各发一次请求既浪费也可能拿到不一致的瞬时值。
 * 这里做「一次加载、多处复用」，失败时静默回退到内置档位（不影响发帖）。
 */
let pending = null

export const useConfigStore = defineStore('config', {
  state: () => ({
    ttlOptions: null,
    defaultTtl: null,
    loaded: false,
  }),
  actions: {
    async load(force = false) {
      if (this.loaded && !force) return
      if (pending) return pending
      pending = getPublicConfig()
        .then((data) => {
          this.ttlOptions = Array.isArray(data?.ttlOptions) && data.ttlOptions.length ? data.ttlOptions : null
          this.defaultTtl = data?.defaultTtl ?? null
          this.loaded = true
        })
        .catch(() => {
          // 公开配置拿不到时沿用前端内置档位；发帖主链路不受影响
        })
        .finally(() => {
          pending = null
        })
      return pending
    },
  },
})
