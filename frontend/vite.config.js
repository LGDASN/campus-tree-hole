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
    // /api 代理到后端 8080，不 rewrite（后端 context-path 为 /api/v1，前端 baseURL 直接写 /api/v1）
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:8080', // 显式 IPv4：node 把 localhost 解析为 ::1 时，仅绑 IPv4 的服务会连不上
        changeOrigin: true,
      },
      '/uploads': {
        target: 'http://127.0.0.1:8080', // 后端 WebConfig 静态映射 /uploads/**
        changeOrigin: true,
      },
    },
  },
})
