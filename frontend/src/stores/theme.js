import { defineStore } from 'pinia'

export const THEMES = [
  // ⭐ plain 是默认主题：浅灰白底 + 低饱和蓝，与后台管理端同一套令牌
  { key: 'plain', label: '清爽白（默认）', icon: 'Sunrise' },
  { key: 'night', label: '深夜树洞', icon: 'Moon' },
  { key: 'ocean', label: '海盐治愈', icon: 'Sunny' },
  { key: 'minimal', label: '极简留白', icon: 'MostlyCloudy' },
]

// ⭐ key 升到 v2：旧的 night/ocean/minimal 选择不再沿用，保证所有浏览器一进来就是新默认（清爽白）。
//    用户仍可在主题菜单里切回深夜/海盐/极简。
const THEME_KEY = 'treehole_theme_v2'

export const useThemeStore = defineStore('theme', {
  state: () => ({
    current: localStorage.getItem(THEME_KEY) || 'plain',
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
