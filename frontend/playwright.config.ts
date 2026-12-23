import { defineConfig, devices } from '@playwright/test'

// E2E: Vite dev-сервер на отдельном порту, ответы бэкенда мокаются в тестах через page.route.
// Файлы *.e2e.ts, чтобы Vitest (он берёт *.test/*.spec) их не трогал.
const PORT = 5174

export default defineConfig({
  testDir: './e2e',
  testMatch: '*.e2e.ts',
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? 'github' : 'list',
  use: {
    baseURL: `http://localhost:${PORT}`,
    locale: 'ru-RU',
    // Service worker PWA перехватил бы fetch мимо page.route
    serviceWorkers: 'block',
    trace: 'retain-on-failure',
    // PW_CHANNEL=chrome — взять установленный Google Chrome вместо скачанного Chromium
    ...(process.env.PW_CHANNEL && { channel: process.env.PW_CHANNEL }),
  },
  projects: [{ name: 'mobile', use: { ...devices['Pixel 7'] } }],
  webServer: {
    command: `npm run dev -- --port ${PORT} --strictPort`,
    url: `http://localhost:${PORT}`,
    reuseExistingServer: !process.env.CI,
  },
})
