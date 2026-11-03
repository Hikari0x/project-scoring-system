import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: {
    host: true,
    port: 5173,
    // 开发环境把 /api 代理到后端服务（Spring Boot :8180），前后端同源联调
    proxy: {
      '/api': 'http://localhost:8180',
    },
  },
})
