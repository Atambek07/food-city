import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import QRCode from 'qrcode'
import { Link, useLocation, useNavigate, useParams, useSearchParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'
import { problemText } from '../../api/problem'
import { useMoney } from '../../components/useMoney'
import { StaleBanner } from '../../components/StaleBanner'
import { restoreLines } from '../../stores/cart'
import { dropCartBackup, readCartBackup } from '../../stores/cartBackup'
import { useStomp } from '../../ws/useStomp'

type Payment = OrderSchemas['Payment']

/** Ссылка учебного банка для QR и кнопки (AT-06): `/bank/pay/{bankPaymentId}`. */
export function bankPath(bankPaymentId: string): string {
  return `/bank/pay/${encodeURIComponent(bankPaymentId)}`
}

/**
 * Оплата `/pay/{paymentId}?token=` (дизайн V2-Pay, ТЗ §6.7): QR учебного банка и «Открыть в банке»;
 * результат приходит по WS `/topic/payments/{id}` (с токеном заказа), PAID → статус заказа,
 * FAILED → новый платёж, EXPIRED → заказ отменён; в обоих случаях «Вернуть корзину» из копии (корзина очищена при заказе).
 * WS сдался после 3 обрывов — баннер и опрос раз в 5 с, пока PENDING.
 */
export function PayPage() {
  const { t } = useTranslation()
  const money = useMoney()
  const navigate = useNavigate()
  const location = useLocation()
  const queryClient = useQueryClient()
  const { paymentId = '' } = useParams()
  const [search] = useSearchParams()
  const token = search.get('token') ?? ''
  // депозит брони (core `createReservation`): token — бронь, после оплаты — её страница `/b/{token}`
  const reservation = search.get('kind') === 'reservation'
  const key = ['payment', paymentId, token]
  const payment = useQuery({
    queryKey: key,
    queryFn: () => api<Payment>('order', `/api/payments/${encodeURIComponent(paymentId)}?token=${encodeURIComponent(token)}`, { auth: false }),
    retry: false,
    // страховка к WS: пока ждём банк, раз в 5 с спрашиваем сами
    refetchInterval: (q) => (q.state.data?.status === 'PENDING' ? 5000 : false),
  })
  const order = useQuery({
    queryKey: ['order', token],
    queryFn: () => api<OrderSchemas['PublicOrder']>('order', `/api/orders/${encodeURIComponent(token)}`, { auth: false }),
    enabled: !!token && !reservation,
  })
  // подписка — только на найденный платёж (404 и чужой токен не держат сокет)
  const live = useStomp<Payment>(payment.data ? `/topic/payments/${encodeURIComponent(paymentId)}` : null, (p) => queryClient.setQueryData(key, p), {
    auth: false,
    headers: { token },
    maxFailures: 3,
    onConnect: () => void payment.refetch(),
  })

  const status = payment.data?.status
  const statusLink = `/${reservation ? 'b' : 'o'}/${encodeURIComponent(token)}`
  useEffect(() => {
    if (status !== 'PAID') return
    if (!reservation) dropCartBackup()
    navigate(statusLink, { replace: true })
  }, [status, statusLink, reservation, navigate])

  const retry = useMutation({
    mutationFn: () => api<Payment>('order', `/api/orders/${encodeURIComponent(token)}/payment`, { method: 'POST', auth: false }),
    onSuccess: (p) => navigate(`/pay/${p.id}?token=${encodeURIComponent(token)}`, { replace: true }),
  })

  const bankId = payment.data?.bankPaymentId
  const qr = useQrSvg(bankId ? `${window.location.origin}${bankPath(bankId)}` : '')
  const backup = reservation ? null : readCartBackup(token)
  const restoreCart = () => {
    if (backup) restoreLines(backup)
    dropCartBackup()
    navigate('/cart')
  }

  return (
    <main className="flex flex-col items-center gap-4 p-6 text-center">
      <p className="text-sm font-bold uppercase tracking-wider text-muted">{order.data ? t('pay.order', { number: order.data.number }) : t('pay.title')}</p>
      {payment.data && <h1 className="text-5xl font-extrabold tracking-tight tabular-nums">{money(payment.data.amount)}</h1>}
      {payment.isLoading && <p role="status" className="text-muted">{t('app.loading')}</p>}
      {payment.error && (
        <div role="alert">
          <p>{problemText(payment.error, t)}</p>
          <button type="button" onClick={() => void payment.refetch()} className="btn btn-primary mt-3">{t('app.retry')}</button>
        </div>
      )}

      {status === 'PENDING' && (
        <>
          <p>{t('pay.hint')}</p>
          {qr && <img src={`data:image/svg+xml;utf8,${encodeURIComponent(qr)}`} alt={t('pay.qrAlt')} className="h-56 w-56 rounded-2xl bg-white p-2" />}
          <p role="status" className="flex items-center gap-2 font-semibold">
            <span aria-hidden="true" className="h-3 w-3 animate-pulse rounded-full bg-st-cooking-ink" />
            {t('pay.waiting')}
          </p>
          {bankId && (
            <Link to={bankPath(bankId)} state={{ back: location.pathname + location.search }} className="btn btn-primary min-h-14 w-full max-w-sm text-lg">{t('pay.openBank')}</Link>
          )}
          {live.failed && <StaleBanner onCheck={() => { live.reconnect(); void payment.refetch() }} />}
          <button type="button" onClick={() => void payment.refetch()} className="btn btn-secondary w-full max-w-sm">{t('pay.check')}</button>
          <Link to={statusLink} className="inline-flex min-h-11 items-center font-semibold text-brand underline">{t(reservation ? 'booking.toReservation' : 'pay.payAtVenue')}</Link>
        </>
      )}

      {status === 'FAILED' && (
        <div role="alert" className="grid w-full max-w-sm gap-3">
          <p className="text-xl font-bold text-st-cancel-ink">{t('pay.failed')}</p>
          {/* новый платёж депозита API не создаёт — гость возвращается к брони */}
          {!reservation && <button type="button" onClick={() => retry.mutate()} disabled={retry.isPending} className="btn btn-primary min-h-14 text-lg">{t('pay.tryAgain')}</button>}
          {retry.error && <p>{problemText(retry.error, t)}</p>}
          <Link to={statusLink} className="btn btn-secondary">{t(reservation ? 'booking.toReservation' : 'pay.payAtVenue')}</Link>
          {backup && <button type="button" onClick={restoreCart} className="btn btn-secondary">{t('pay.restoreCart')}</button>}
        </div>
      )}

      {status === 'EXPIRED' && (
        <div role="alert" className="grid w-full max-w-sm gap-3">
          <p className="text-xl font-bold">{t(reservation ? 'booking.depositExpired' : 'pay.expired')}</p>
          {backup
            ? <button type="button" onClick={restoreCart} className="btn btn-primary min-h-14 text-lg">{t('pay.restoreCart')}</button>
            : <Link to={reservation ? statusLink : '/'} className="btn btn-primary min-h-14 text-lg">{t(reservation ? 'booking.toReservation' : 'pay.rebuild')}</Link>}
        </div>
      )}

      {status === 'REFUNDED' && (
        <div role="alert" className="grid w-full max-w-sm gap-3">
          <p className="text-xl font-bold">{t('pay.refunded')}</p>
          <Link to={statusLink} className="btn btn-primary">{t(reservation ? 'booking.toReservation' : 'pay.toStatus')}</Link>
        </div>
      )}
    </main>
  )
}

function useQrSvg(text: string): string {
  const [svg, setSvg] = useState('')
  useEffect(() => {
    if (!text) return
    QRCode.toString(text, { type: 'svg', margin: 1, errorCorrectionLevel: 'M' })
      .then(setSvg)
      .catch((e: unknown) => console.error('QR не построен', e))
  }, [text])
  return text ? svg : ''
}
