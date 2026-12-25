// Web Push в service worker (ТЗ §12 [Э2], AT-14b-webpush). Подключается в sw.js от vite-plugin-pwa через
// workbox.importScripts. Payload от order-service: {title, body, url, tag}; клик открывает страницу заказа/брони.
self.addEventListener('push', (event) => {
  let data = {}
  try {
    data = event.data ? event.data.json() : {}
  } catch {
    data = { body: event.data ? event.data.text() : '' }
  }
  event.waitUntil(
    self.registration.showNotification(data.title || 'Food City', {
      body: data.body || '',
      icon: '/icon.svg',
      badge: '/icon.svg',
      // одно уведомление на заказ: новое заменяет старое, а не копится
      tag: data.tag,
      renotify: Boolean(data.tag),
      data: { url: data.url || '/' },
    }),
  )
})

self.addEventListener('notificationclick', (event) => {
  event.notification.close()
  const url = new URL(event.notification.data?.url || '/', self.location.origin).href
  event.waitUntil(
    self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((windows) => {
      const open = windows.find((w) => w.url === url)
      return open ? open.focus() : self.clients.openWindow(url)
    }),
  )
})
