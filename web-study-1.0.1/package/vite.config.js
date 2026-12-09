import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { resolve } from 'path'

const backendUrl = process.env.LABCORE_DEV_BACKEND_URL || 'http://localhost:8080'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': resolve(__dirname, 'src')
    }
  },
  server: {
    host: '0.0.0.0',
    port: 5173,
    watch: {
      // Windows 下编辑器/工具写入时会生成临时文件，监听它会导致 EBUSY 崩溃
      ignored: ['**/.*.tmpdir/**', '**/.*.tmp']
    },
    proxy: {
      '/api': {
        // 开发环境代理到本地后端 (本地开发用)
        target: backendUrl,
        changeOrigin: true
      },
      '/lite': {
        target: backendUrl,
        changeOrigin: true
      }
    }
  },
  build: {
    outDir: 'dist',
    assetsDir: 'assets',
    sourcemap: false
  }
})

