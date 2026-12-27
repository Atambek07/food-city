import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, ApiError, type OrderSchemas, type Schemas } from '../../api/client'
import { bishkekParts } from '../../components/bishkekTime'
import { ReviewForm } from '../reviews/Reviews'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { useMoney } from '../../components/useMoney'
import { decodeJwt } from '../../auth/jwt'
import { useAuth } from '../../stores/auth'
import { useMyOrders } from '../../stores/myOrders'

/** «24.12» по Бишкеку. */
const day = (iso: string) => bishkekParts(Date.parse(iso)).date.split('-').reverse().slice(0, 2).join('.')

/**
 * Кабинет `/me` (дизайн V2-Account): профиль и заказы аккаунта (`GET /api/me`, `GET /api/me/orders`),
 * плюс заказы с этого устройства — они есть и у гостя без входа (V2-Burger ④).
 * Брони аккаунта — `GET /api/me/reservations` (AT-12c). Баллы и адреса — когда появятся их API (AT-14).
 */
export function MePage() {
  const { t } = useTranslation()
  const l = useLocalized()
  const money = useMoney()
  const { accessToken, logout } = useAuth()
  const { orders: device, clear: clearDevice } = useMyOrders()
  const me = useQuery({ queryKey: ['me'], queryFn: () => api<Schemas['User']>('core', '/api/me'), enabled: !!accessToken })
  const orders = useQuery({
    queryKey: ['me', 'orders'],
    queryFn: () => api<OrderSchemas['Order'][]>('order', '/api/me/orders'),
    enabled: !!accessToken,
    retry: false,
  })
  const customer = decodeJwt(accessToken)?.role === 'CUSTOMER'
  const reservations = useQuery({
    queryKey: ['me', 'reservations'],
    // 404 — API ещё не выкачен: просто пустой список
    queryFn: () => api<Schemas['Reservation'][]>('core', '/api/me/reservations').catch((e: unknown) => {
      if (e instanceof ApiError && e.status === 404) return []
      throw e
    }),
    enabled: customer,
  })

  return (
    <main className="grid gap-4 p-4 pb-10">
      {accessToken ? (
        <section aria-label={t('account.profile')} className="rounded-2xl bg-peach p-4">
          <QueryState isLoading={me.isLoading} error={me.error} onRetry={() => void me.refetch()} />
          {me.data && (
            <>
              <h1 className="text-2xl font-semibold">{me.data.name}</h1>
              <p className="tabular-nums text-muted">{me.data.phone}</p>
            </>
          )}
        </section>
      ) : (
        <section className="rounded-2xl bg-peach p-4">
          <h1 className="text-2xl font-semibold">{t('nav.myOrders')}</h1>
          <p className="mt-1">{t('account.loginForHistory')}</p>
          <Link to="/login?next=/me" className="btn btn-primary mt-3 w-full">{t('nav.login')}</Link>
        </section>
      )}

      {customer && <LoyaltyCard />}

      {accessToken && (
        <section aria-label={t('account.orders')}>
          <h2 className="mb-2 text-lg font-semibold">{t('account.orders')}</h2>
          <QueryState isLoading={orders.isLoading} error={orders.error} onRetry={() => void orders.refetch()} />
          {orders.data?.length === 0 && <p className="text-muted">{t('account.noOrders')}</p>}
          <ul className="grid gap-2">
            {orders.data?.map((o) => (
              <li key={o.id}>
                <Link to={`/o/${encodeURIComponent(o.publicToken)}`} className="block rounded-2xl bg-white p-4">
                  <span className="flex justify-between font-semibold">
                    <span>{o.number} · {day(o.createdAt)}</span>
                    <span className="tabular-nums">{money(o.total)}</span>
                  </span>
                  <span className="block text-sm text-muted">{t(`orderStatus.${o.status}`)} · {o.venueOrders.flatMap((v) => v.items.map((i) => l(i.name))).join(', ')}</span>
                </Link>
                {/* отзыв — после завершения заказа, на каждую выданную точку (ТЗ §6.10) */}
                {o.status === 'COMPLETED' && o.venueOrders.filter((v) => v.status === 'HANDED_OVER').map((v) => <ReviewForm key={v.id} venueOrder={v} />)}
              </li>
            ))}
          </ul>
        </section>
      )}

      {customer && (
        <section aria-label={t('account.reservations')}>
          <div className="mb-2 flex items-center justify-between gap-2">
            <h2 className="text-lg font-semibold">{t('account.reservations')}</h2>
            <Link to="/booking" className="btn text-brand underline">{t('booking.title')}</Link>
          </div>
          <QueryState isLoading={reservations.isLoading} error={reservations.error} onRetry={() => void reservations.refetch()} />
          {reservations.data?.length === 0 && <p className="text-muted">{t('account.noReservations')}</p>}
          <ul className="grid gap-2">
            {reservations.data?.map((r) => (
              <li key={r.id}>
                <Link to={`/b/${encodeURIComponent(r.publicToken)}`} className="flex min-h-11 items-center justify-between rounded-2xl bg-white px-4 py-3 font-semibold">
                  <span>{day(r.startsAt)} · {t('booking.guestsN', { n: r.guests })}</span>
                  <span className="text-muted">{t(`reservationStatus.${r.status}`)}</span>
                </Link>
              </li>
            ))}
          </ul>
        </section>
      )}

      <section aria-label={t('account.deviceOrders')}>
        <div className="mb-2 flex items-center justify-between gap-2">
          <h2 className="text-lg font-semibold">{t('account.deviceOrders')}</h2>
          {device.length > 0 && <button type="button" onClick={clearDevice} className="btn text-brand underline">{t('account.clearDevice')}</button>}
        </div>
        {device.length === 0 ? (
          <p className="text-muted">{t('account.noOrders')}</p>
        ) : (
          <ul className="grid gap-2">
            {device.map((o) => (
              <li key={o.token}>
                <Link to={`/o/${encodeURIComponent(o.token)}`} className="flex min-h-11 items-center justify-between rounded-2xl bg-white px-4 py-3 font-semibold">
                  <span>{o.number}</span>
                  <span className="text-muted">{day(o.createdAt)}</span>
                </Link>
              </li>
            ))}
          </ul>
        )}
      </section>

      {accessToken && <button type="button" onClick={logout} className="btn btn-secondary">{t('staff.logout')}</button>}
    </main>
  )
}

/** Баллы клиента (ТЗ §6.9, AT-14b-loyalty): баланс и последние операции. */
function LoyaltyCard() {
  const { t } = useTranslation()
  const money = useMoney()
  const account = useQuery({
    queryKey: ['loyalty'],
    queryFn: () => api<{ balance: string; transactions: { type: string; amount: string; orderId: number; createdAt: string }[] }>('order', '/api/me/loyalty'),
  })
  // второстепенный блок: пока грузится или не загрузился — не показываем, кабинет работает без него
  if (!account.data) return null
  return (
    <section aria-label={t('loyalty.title')} className="rounded-2xl bg-white p-4">
      <h2 className="flex justify-between text-lg font-semibold"><span>{t('loyalty.title')}</span><span className="tabular-nums">{money(account.data.balance)}</span></h2>
      <p className="text-sm text-muted">{t('loyalty.rules')}</p>
      {account.data.transactions.length > 0 && (
        <ul className="mt-2 grid gap-1 text-sm">
          {account.data.transactions.slice(0, 10).map((tx) => (
            <li key={`${tx.orderId}-${tx.type}`} className="flex justify-between">
              <span>{t(`loyalty.tx.${tx.type}`)} · {new Date(tx.createdAt).toLocaleDateString()}</span>
              <span className={`tabular-nums ${tx.amount.startsWith('-') ? '' : 'text-brand'}`}>{tx.amount.startsWith('-') ? '' : '+'}{tx.amount}</span>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
