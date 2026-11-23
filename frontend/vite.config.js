import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5173,
    host: '127.0.0.1', // 显式 IPv4：Windows 上 localhost 可能只绑 ::1，导致 curl 等 IPv4 客户端连不上
    // ⭐ 忽略"原子写入"留下的临时文件：某些编辑器/工具保存文件时会在同目录建
    //    `.xxx.<pid>.<uuid>.tmpdir/` 再 rename。Vite 的 watcher 一旦 watch 到这类
    //    正被锁定的文件会 EBUSY 直接崩掉 dev server（本机已复现两次）。
    //    忽略它们不影响热更：真正被改的是最终文件本身。
    watch: {
      ignored: ['**/.*.tmpdir/**', '**/*.tmp', '**/*.swp', '**/*~'],
    },
    // /api 代理到后端 8080，不 rewrite（后端 context-path 为 /api/v1，前端 baseURL 直接写 /api/v1）
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:8080', // 显式 IPv4：node 把 localhost 解析为 ::1 时，仅绑 IPv4 的服务会连不上
        changeOrigin: true,
      },
    },
  },
})
