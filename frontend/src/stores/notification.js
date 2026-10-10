import { defineStore } from 'pinia'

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
  },
})
