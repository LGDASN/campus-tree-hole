import { defineStore } from 'pinia'

export const THEMES = [
  { key: 'night', label: '深夜树洞', icon: 'Moon' },
  { key: 'ocean', label: '海盐治愈', icon: 'Sunny' },
  { key: 'minimal', label: '极简留白', icon: 'MostlyCloudy' },
]

const THEME_KEY = 'treehole_theme'

export const useThemeStore = defineStore('theme', {
  state: () => ({
    current: localStorage.getItem(THEME_KEY) || 'night',
  }),
  getters: {
    isDark: (state) => state.current === 'night',
  },
  actions: {
    apply() {
      const root = document.documentElement
      root.setAttribute('data-theme', this.current)
      root.classList.toggle('dark', this.current === 'night')
      root.style.colorScheme = this.current === 'night' ? 'dark' : 'light'
    },
    setTheme(key) {
      if (!THEMES.some((t) => t.key === key)) return
      this.current = key
      localStorage.setItem(THEME_KEY, key)
      this.apply()
    },
  },
})
