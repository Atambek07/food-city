/// <reference types="vitest/config" />
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { VitePWA } from 'vite-plugin-pwa'

// Префиксы /core и /order срезаются, как в Caddy (docs/decisions.md 2026-12-21)
export default defineConfig({
  plugins: [
    react(),
    tailwindcss(),
    VitePWA({
      registerType: 'autoUpdate',
      manifest: {
        name: 'Food City',
        short_name: 'Food City',
        lang: 'ru',
        theme_color: '#761E37',
        background_color: '#FDF1EA',
        display: 'standalone',
        start_url: '/',
        icons: [{ src: '/icon.svg', sizes: 'any', type: 'image/svg+xml' }],
      },
      // Web Push (AT-14b-webpush): обработчики push и клика по уведомлению — в public/push-sw.js
      workbox: { importScripts: ['push-sw.js'] },
    }),
  ],
  server: {
    port: 5173,
    proxy: {
      '/core': { target: 'http://localhost:8081', rewrite: (path) => path.replace(/^\/core/, '') },
      '/order/ws': { target: 'ws://localhost:8082', ws: true, rewrite: (path) => path.replace(/^\/order/, '') },
      '/order': { target: 'http://localhost:8082', rewrite: (path) => path.replace(/^\/order/, '') },
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
  },
})
