import type { TFunction } from 'i18next'
import { useEffect, useRef, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'
import { problemText } from '../../api/problem'
import { bishkekParts, hhmm } from '../../components/bishkekTime'
import { Dialog } from '../../components/Dialog'
import { PushButton } from '../../components/PushButton'
import { QueryState } from '../../components/QueryState'
import { StaleBanner } from '../../components/StaleBanner'
import { Stages, type Stage } from '../../components/Stages'
import { useLocalized } from '../../components/useLocalized'
import { useMoney } from '../../components/useMoney'
import { useStomp } from '../../ws/useStomp'

type Order = OrderSchemas['PublicOrder']
type VoStatus = OrderSchemas['VenueOrderStatus']

/** Гость отменяет, пока ни одна кухня не приняла (order.yaml `cancelOrder`). */
const CANCELLABLE: VoStatus[] = ['AWAITING_PAYMENT', 'SCHEDULED', 'HELD', 'NEW']
const CARD: Record<VoStatus, string> = {
  AWAITING_PAYMENT: 'bg-st-new text-st-new-ink',
  SCHEDULED: 'bg-st-new text-st-new-ink',
  HELD: 'bg-st-new text-st-new-ink',
  NEW: 'bg-st-new text-st-new-ink',
  COOKING: 'bg-st-cooking text-st-cooking-ink',
  READY: 'bg-st-ready text-st-ready-ink',
  HANDED_OVER: 'bg-st-ready text-st-ready-ink',
  CANCELLED: 'bg-st-cancel text-st-cancel-ink',
}

/**
 * Статус заказа `/o/{token}` (дизайн V2-Status, V2-StatusDelivery, V2-StatusCancelled): карточка на каждую точку,
 * обновление по WS `/topic/orders/{token}`, отмена до принятия кухней, возврат при отмене, курьер, Telegram (AT-11).
 */
export function StatusPage() {
  const { t } = useTranslation()
  const l = useLocalized()
  const money = useMoney()
  const queryClient = useQueryClient()
  const { token = '' } = useParams()
  const key = ['order', token]
  const path = `/api/orders/${encodeURIComponent(token)}`
  const wsFailed = useRef(false)
  const order = useQuery({
    queryKey: key,
    queryFn: () => api<Order>('order', path, { auth: false }),
    // WS сдался — страхуемся опросом раз в 15 с
    refetchInterval: () => (wsFailed.current ? 15_000 : false),
  })
  // подписка — только на найденный заказ: 404 не держит сокет
  const live = useStomp<Order>(order.data ? `/topic/orders/${encodeURIComponent(token)}` : null, (o) => queryClient.setQueryData(key, o), {
    auth: false,
    maxFailures: 3,
    onConnect: () => void order.refetch(),
  })
  wsFailed.current = live.failed
  // 503 — бот не настроен: кнопки нет (order.yaml getOrderTelegramLink)
  const telegram = useQuery({
    queryKey: ['telegram', token],
    queryFn: () => api<OrderSchemas['TelegramLink']>('order', `${path}/telegram-link`, { auth: false }),
    retry: false,
    staleTime: Infinity,
  })
  const [confirmCancel, setConfirmCancel] = useState(false)
  const cancel = useMutation({
    mutationFn: () => api<Order>('order', `${path}/cancel`, { method: 'POST', auth: false }),
    onSuccess: (o) => {
      queryClient.setQueryData(key, o)
      setConfirmCancel(false)
    },
  })
  useVibrateOnReady(order.data)

  const o = order.data
  if (!o) return <main className="p-4"><QueryState isLoading={order.isLoading} error={order.error} onRetry={() => void order.refetch()} /></main>

  const cancelled = o.status === 'CANCELLED'
  const paidOnline = o.paymentMethod === 'ONLINE' && (o.paymentStatus === 'PAID' || o.paymentStatus === 'REFUNDED')
  // сумму возврата не считаем на клиенте (частичные возвраты): в PublicOrder её нет — пишем без числа
  const refunding = paidOnline && (cancelled || o.venueOrders.some((v) => v.status === 'CANCELLED'))
  // ссылку на бота открываем, только если она действительно в Telegram
  const telegramUrl = telegram.data?.url.startsWith('https://t.me/') ? telegram.data.url : null
  const canCancel = !cancelled && o.venueOrders.every((v) => CANCELLABLE.includes(v.status))
  const where = o.type === 'DINE_IN' && o.tableNumber ? t('status.table', { number: o.tableNumber }) : t(`checkout.types.${o.type}`)

  return (
    <main className="grid gap-4 p-4 pb-10">
      <header className="text-center">
        {/* «Не оплачен» при наличных читалось как проблема: гость платит при получении — так и пишем */}
        <p className="text-sm font-medium text-muted">{o.paymentStatus === 'UNPAID' && o.paymentMethod !== 'ONLINE' ? t('status.payOnReceipt', { method: t(`payMethod.${o.paymentMethod}`) }) : t(`payStatus.${o.paymentStatus}`)} · {where}</p>
        <h1 className="ticket mt-2 text-5xl font-semibold tracking-tight tabular-nums text-brand">{o.number}</h1>
        <p className="mt-3 font-medium">{cancelled ? t('status.cancelled') : <HowToGet order={o} />}</p>
        {cancelled && o.cancelReason && <p className="mt-1">{t('staff.reason')}: {o.cancelReason}</p>}
      </header>

      {o.status === 'AWAITING_PAYMENT' && o.paymentMethod === 'ONLINE' && o.paymentId && (
        <Link to={`/pay/${o.paymentId}?token=${encodeURIComponent(token)}`} className="btn btn-primary min-h-14 text-lg">{t('status.payNow', { total: money(o.total) })}</Link>
      )}

      {o.type === 'DELIVERY' && !cancelled && <Stages label={t('booking.stages')} stages={deliveryStages(o, t)} />}

      {live.failed && <StaleBanner onCheck={() => { live.reconnect(); void order.refetch() }} />}

      {refunding && (
        <p role="status" className="rounded-2xl bg-white p-4">
          <span className="font-semibold">{t(cancelled ? 'status.refundAll' : 'status.refundPart')}</span>
          <span className="block text-sm text-muted">{t('status.refundHint')}</span>
        </p>
      )}

      <ul className="grid gap-3" aria-live="polite">
        {o.venueOrders.map((v) => (
          <li key={v.id} className={`rounded-2xl p-4 ${CARD[v.status]}`}>
            <p className="flex flex-wrap items-baseline justify-between gap-x-2">
              <span className="text-lg font-semibold">{l(v.venueName)}</span>
              <span className="font-semibold">
                {t(`voStatus.${v.status}`)}
                {v.status === 'COOKING' && v.etaMinutes ? ` · ${t('status.eta', { minutes: v.etaMinutes })}` : ''}
              </span>
            </p>
            <p className="mt-1 text-sm">{v.items.map((i) => (i.qty > 1 ? `${l(i.name)} ×${i.qty}` : l(i.name))).join(', ')}</p>
            {v.status === 'READY' && <p className="mt-1 text-sm font-semibold">{o.type === 'DELIVERY' ? t('status.readyCourier') : o.type === 'DINE_IN' && o.serveToTable ? t('status.readyServe') : t('status.readyPickup')}</p>}
            {v.status === 'CANCELLED' && !cancelled && <p className="mt-1 text-sm font-semibold">{t('status.venueCancelled')}</p>}
            {v.status === 'CANCELLED' && v.cancelReason && v.cancelReason !== o.cancelReason && <p className="mt-1 text-sm">{t('staff.reason')}: {v.cancelReason}</p>}
          </li>
        ))}
      </ul>

      {o.delivery?.courier && (
        <section aria-label={t('status.courier')} className="rounded-2xl bg-white p-4">
          <p className="font-semibold">{t('status.courierName', { name: o.delivery.courier.name })}</p>
          <a href={`tel:${o.delivery.courier.phone}`} className="btn btn-primary mt-2 w-full">{t('status.call')}</a>
        </section>
      )}

      <section aria-label={t('cart.summary')} className="grid gap-1 rounded-2xl bg-white p-4">
        <p className="flex justify-between"><span>{t('cart.subtotal')}</span><span className="tabular-nums">{money(o.subtotal)}</span></p>
        {o.type === 'DELIVERY' && <p className="flex justify-between"><span>{t('checkout.deliveryFee')}</span><span className="tabular-nums">{money(o.deliveryFee)}</span></p>}
        <p className="flex justify-between text-lg font-semibold"><span>{t('cart.total')}</span><span className="tabular-nums">{money(o.total)}</span></p>
        <p className="text-sm text-muted">{t(`payMethod.${o.paymentMethod}`)}</p>
      </section>

      {telegramUrl && !cancelled && (
        <a href={telegramUrl} target="_blank" rel="noopener noreferrer" className="btn btn-secondary">{t('status.telegram')}</a>
      )}
      {!cancelled && <PushButton subject="orders" token={token} />}

      {canCancel && (
        <>
          {/* экран ожидания успокаивает, а не зовёт отменить: отмена — тихая ссылка, как у брони */}
          <button type="button" onClick={() => setConfirmCancel(true)} className="mx-auto inline-flex min-h-11 items-center font-semibold text-st-cancel-ink underline underline-offset-4">{t('status.cancel')}</button>
          <p className="-mt-2 text-center text-sm text-muted">{t('status.cancelHint')}</p>
        </>
      )}
      {confirmCancel && (
        <Dialog title={t('status.cancelTitle')} onClose={() => setConfirmCancel(false)} error={cancel.error ? problemText(cancel.error, t) : null}>
          <p>{paidOnline ? t('status.cancelPaid') : t('status.cancelText')}</p>
          <div className="mt-4 flex gap-2">
            <button type="button" onClick={() => setConfirmCancel(false)} className="btn btn-secondary flex-1">{t('status.keep')}</button>
            <button type="button" onClick={() => cancel.mutate()} disabled={cancel.isPending} className="btn btn-danger flex-1">{t('status.cancelConfirm')}</button>
          </div>
        </Dialog>
      )}
      {cancelled && <Link to="/" className="btn btn-primary">{t('status.orderAgain')}</Link>}
    </main>
  )
}

/** Где и как получить заказ — одной строкой под номером. */
function HowToGet({ order }: { order: Order }) {
  const { t } = useTranslation()
  if (order.type === 'DINE_IN') return <>{order.serveToTable ? t('status.serve') : t('status.selfPickup')}</>
  if (order.type === 'PREORDER' && order.scheduledAt) {
    const at = bishkekParts(Date.parse(order.scheduledAt))
    return <>{t('status.scheduled', { time: hhmm(at.minutes), date: at.date.split('-').reverse().slice(0, 2).join('.') })}</>
  }
  if (order.type === 'DELIVERY') return <>{t('status.deliveryHow')}</>
  return <>{t('status.pickup')}</>
}

const DELIVERY_FLOW = ['AWAITING_PAYMENT', 'ACTIVE', 'READY_FOR_DELIVERY', 'OUT_FOR_DELIVERY', 'COMPLETED'] as const

/** Доставка по шагам: принят → готовим (≈ N мин) → передаём курьеру → в пути → доставлен. */
export function deliveryStages(order: Order, t: TFunction): Stage[] {
  const at = Math.max(0, DELIVERY_FLOW.indexOf(order.status as (typeof DELIVERY_FLOW)[number]))
  const eta = Math.max(0, ...order.venueOrders.filter((v) => v.status === 'COOKING').map((v) => v.etaMinutes ?? 0))
  const rows: Omit<Stage, 'state'>[] = [
    { key: 'accepted', title: t('status.stAccepted'), sub: order.status === 'AWAITING_PAYMENT' ? t('status.stAwaitingPay') : undefined },
    { key: 'cooking', title: t('status.stCooking'), sub: eta ? t('status.eta', { minutes: eta }) : undefined },
    { key: 'courier', title: t('status.stCourier') },
    { key: 'onWay', title: t('status.stOnWay'), sub: order.delivery?.courier ? t('status.courierName', { name: order.delivery.courier.name }) : undefined },
    { key: 'delivered', title: t('status.stDelivered') },
  ]
  // этап i: 0 — принят, далее по статусу заказа; COMPLETED — все готово
  return rows.map((r, i) => ({ ...r, state: order.status === 'COMPLETED' || i < at ? 'done' : i === at ? 'now' : 'next' }))
}

/** Вибрация, когда точка перешла в «Готово» (дизайн V2-Status ②). */
function useVibrateOnReady(order: Order | undefined) {
  const ready = useRef<Set<number> | null>(null)
  useEffect(() => {
    if (!order) return
    const now = new Set(order.venueOrders.filter((v) => v.status === 'READY').map((v) => v.id))
    if (ready.current && [...now].some((id) => !ready.current!.has(id))) navigator.vibrate?.(300)
    ready.current = now
  }, [order])
}
