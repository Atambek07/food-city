import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api } from '../api/client'

type State = 'idle' | 'busy' | 'on' | 'denied' | 'error'

/** VAPID-ключ base64url → байты для pushManager.subscribe. */
export function keyBytes(base64url: string): Uint8Array<ArrayBuffer> {
  const base64 = (base64url + '='.repeat((4 - (base64url.length % 4)) % 4)).replace(/-/g, '+').replace(/_/g, '/')
  return Uint8Array.from(atob(base64), (c) => c.charCodeAt(0))
}

const supported = () => typeof window !== 'undefined' && 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window

/**
 * «Уведомления в браузере» (ТЗ §12 [Э2], AT-14b-webpush) на странице заказа или брони: разрешение → подписка
 * service worker → `POST /order/api/{orders|reservations}/{token}/push-subscribe`. Кнопки нет, если браузер не умеет
 * Web Push или сервер его выключил (503 на ключ). Уведомления показывает `public/push-sw.js`.
 */
export function PushButton({ subject, token }: { subject: 'orders' | 'reservations'; token: string }) {
  const { t } = useTranslation()
  const [state, setState] = useState<State>(() => (supported() && Notification.permission === 'denied' ? 'denied' : 'idle'))
  const key = useQuery({
    queryKey: ['push-key'],
    queryFn: () => api<{ publicKey: string }>('order', '/api/push/public-key', { auth: false }),
    enabled: supported(),
    retry: false,
    staleTime: Infinity,
  })
  if (!supported() || !key.data) return null

  const enable = async () => {
    setState('busy')
    try {
      if ((await Notification.requestPermission()) !== 'granted') {
        setState('denied')
        return
      }
      const registration = await navigator.serviceWorker.ready
      const subscription = await registration.pushManager.subscribe({
        userVisibleOnly: true,
        applicationServerKey: keyBytes(key.data.publicKey),
      })
      await api('order', `/api/${subject}/${encodeURIComponent(token)}/push-subscribe`, {
        method: 'POST',
        auth: false,
        body: JSON.stringify(subscription.toJSON()),
      })
      setState('on')
    } catch (e) {
      console.error('Web Push: подписка не удалась', e)
      setState('error')
    }
  }

  if (state === 'on') return <p role="status" className="text-center text-sm text-muted">{t('push.on')}</p>
  return (
    <div className="grid gap-1">
      <button type="button" onClick={() => void enable()} disabled={state === 'busy' || state === 'denied'} className="btn btn-secondary">
        {t('push.enable')}
      </button>
      {state === 'denied' && <p className="text-center text-sm text-muted">{t('push.denied')}</p>}
      {state === 'error' && <p role="alert" className="text-center text-sm text-st-cancel-ink">{t('push.error')}</p>}
    </div>
  )
}
