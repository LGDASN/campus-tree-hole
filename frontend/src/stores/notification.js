import { defineStore } from 'pinia'
import { getUnreadCount } from '@/api/notification'

export const useNotificationStore = defineStore('notification', {
  state: () => ({
    unreadCount: 0,
  }),
  actions: {
    setUnread(n) {
      this.unreadCount = n
    },
    clear() {
      this.unreadCount = 0
    },
    // 未读数走轻量接口(契约 3.7.2);失败时 request 层已 toast,角标保持原值
    async fetchUnread() {
      try {
        this.unreadCount = (await getUnreadCount()).unreadCount
      } catch {
        // 静默:角标是锦上添花,不因它打断用户
      }
    },
    // 单条已读后本地递减(乐观更新),下次 fetchUnread 以服务端为准校准
    decrement() {
      if (this.unreadCount > 0) this.unreadCount -= 1
    },
  },
})
