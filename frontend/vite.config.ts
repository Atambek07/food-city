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
        icons: [
          { src: '/icon.svg', sizes: 'any', type: 'image/svg+xml' },
          { src: '/pwa-192.png', sizes: '192x192', type: 'image/png' },
          { src: '/pwa-512.png', sizes: '512x512', type: 'image/png' },
          // знак в безопасной зоне 80 %: Android обрезает иконку кругом или «каплей»
          { src: '/pwa-maskable-512.png', sizes: '512x512', type: 'image/png', purpose: 'maskable' },
        ],
      },
      // Web Push (AT-14b-webpush): обработчики push и клика по уведомлению — в public/push-sw.js
      workbox: {
        importScripts: ['push-sw.js'],
        // В precache только то, что нужно гостю сразу, и планшет зала (работает без сети); страницы персонала (отдельные файлы) кэшируются,
        // когда их откроют, — иначе телефон гостя в фоне докачивает ~650 КБ кода кухни и админки
        globPatterns: ['index.html', 'assets/index-*.{js,css}', 'assets/TabletPage-*.js'],
        runtimeCaching: [
          {
            urlPattern: ({ sameOrigin, url }) => sameOrigin && url.pathname.startsWith('/assets/'),
            handler: 'CacheFirst',
            options: { cacheName: 'assets', expiration: { maxEntries: 100 } },
          },
          {
            urlPattern: ({ sameOrigin, url }) => sameOrigin && /^\/core\/api\/venues(?:\/[^/]+\/menu)?$/.test(url.pathname),
            handler: 'NetworkFirst',
            // плохая сеть: через 4 с показываем сохранённое меню, а не пустой экран
            options: { cacheName: 'public-menus', networkTimeoutSeconds: 4, cacheableResponse: { statuses: [200] } },
          },
          {
            urlPattern: ({ sameOrigin, url }) => sameOrigin && url.pathname.startsWith('/core/files/dishes/'),
            handler: 'CacheFirst',
            options: {
              cacheName: 'dish-photos',
              expiration: { maxEntries: 150 },
              // ?size=small до готовности копии — редирект на само фото: его не кэшируем под адресом копии,
              // иначе гость так и не увидел бы лёгкую картинку
              plugins: [{ cacheWillUpdate: async ({ response }) => (response.status === 200 && !response.redirected ? response : null) }],
            },
          },
        ],
      },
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
