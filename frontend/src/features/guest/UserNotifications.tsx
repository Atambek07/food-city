import { useState } from 'react'
import { Link } from 'react-router'
import { useTranslation } from 'react-i18next'
import { decodeJwt } from '../../auth/jwt'
import { useAuth } from '../../stores/auth'
import { useStomp } from '../../ws/useStomp'

/** Тело `/user/queue/notifications` (ЛР 8): смена статуса заказа вошедшего клиента. */
interface OrderStatusNotification {
  token: string
  number: string
  status: string
}

/**
 * Личные уведомления вошедшему клиенту (CUSTOMER) из STOMP-очереди `/user/queue/notifications`: сервер шлёт их
 * через `convertAndSendToUser` только в сессии с этим `sub`. Показываем последнее — плашка со ссылкой на заказ.
 */
export function UserNotifications() {
  const { t } = useTranslation()
  const role = useAuth((s) => decodeJwt(s.accessToken)?.role)
  const [last, setLast] = useState<OrderStatusNotification | null>(null)
  useStomp<OrderStatusNotification>(role === 'CUSTOMER' ? '/user/queue/notifications' : null, setLast)
  if (!last) return null
  // статус подзаказа (COOKING, READY…) или всего заказа (OUT_FOR_DELIVERY…)
  const status = t(`voStatus.${last.status}`, { defaultValue: t(`orderStatus.${last.status}`, { defaultValue: last.status }) })
  return (
    <div role="status" className="m-3 flex items-center gap-2 rounded-xl bg-st-ready p-3 text-st-ready-ink">
      <Link to={`/o/${last.token}`} onClick={() => setLast(null)} className="mr-auto font-semibold underline">
        {t('userNotify.order', { number: last.number, status })}
        <span className="sr-only"> — {t('userNotify.open')}</span>
      </Link>
      <button type="button" onClick={() => setLast(null)} aria-label={t('userNotify.close')} className="flex h-11 w-11 items-center justify-center rounded-full">
        <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
      </button>
    </div>
  )
}
