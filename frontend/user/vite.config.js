import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'path'

// https://vitejs.dev/config/
export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, 'src')
    }
  },
  server: {
    host: '0.0.0.0',
    port: 3000,
    cors: true,
    proxy: {
      // 统一管理后台：/admin 代理到 Art Design Pro 管理后台（frontend/admin，默认 5175）
      '/admin': {
        target: 'http://127.0.0.1:5175',
        changeOrigin: true,
        ws: true
      },
      // 统一后台经主站端口访问时，/api 透传到主应用
      '/api': {
        target: 'http://127.0.0.1:8123',
        changeOrigin: true,
        ws: true
      }
    }
  }
})
