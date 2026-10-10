import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import 'element-plus/dist/index.css'
import 'element-plus/theme-chalk/dark/css-vars.css' // EP 官方深色变量（随 element-plus 发布，非新依赖）
import './assets/themes.css' // 三主题令牌（必须在 EP 深色变量之后，同名变量以本文件为准）
import './assets/main.css'

import App from './App.vue'
import router from './router'
import { useThemeStore } from './stores/theme'

const app = createApp(App)

// 顺序：Pinia 先于 Router —— 路由守卫与请求拦截器里 useUserStore() 依赖已安装的 Pinia
app.use(createPinia())

// 启动即应用持久化主题（默认 night）
useThemeStore().apply()

app.use(router)
app.use(ElementPlus, { locale: zhCn })

// 全量注册图标组件（管理端菜单等场景直接 <el-icon><xxx /></el-icon>）
for (const [name, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(name, component)
}

app.mount('#app')
