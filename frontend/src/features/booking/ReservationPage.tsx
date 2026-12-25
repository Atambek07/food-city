import type { TFunction } from 'i18next'
import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api } from '../../api/client'
import { problemText } from '../../api/problem'
import { hhmm } from '../../components/bishkekTime'
import { Dialog } from '../../components/Dialog'
import { PushButton } from '../../components/PushButton'
import { QueryState } from '../../components/QueryState'
import { useMoney } from '../../components/useMoney'
import { CANCELLABLE, FINAL, formatDate, icsFile, minutesOf, NO_SHOW_AFTER_MIN, refundDeadline, REFUND_BEFORE_H, type Reservation } from './rules'

type Step = { key: string; title: string; sub: string; state: 'done' | 'now' | 'next' }

/**
 * Бронь по секретной ссылке `/b/{token}` (эталоны V2-Book5, V2-BookEnded): этапы, оплата депозита, .ics, Telegram,
 * отмена с последствиями для депозита; концы брони — отменена / не пришли / завершена.
 * ⚠ Топик WS страницы брони не утверждён (order.yaml `internalNotifyReservation`) — опрос раз в 30 с.
 * ⚠ В `Reservation` нет номера стола, имени зоны и этажа — место показываем без них.
 */
export function ReservationPage() {
  const { t, i18n } = useTranslation()
  const money = useMoney()
  const queryClient = useQueryClient()
  const { token = '' } = useParams()
  const key = ['reservation', token]
  const path = `/api/reservations/${encodeURIComponent(token)}`
  const reservation = useQuery({
    queryKey: key,
    queryFn: () => api<Reservation>('core', path, { auth: false }),
    refetchInterval: (q) => (q.state.data && !FINAL.includes(q.state.data.status) ? 30_000 : false),
  })
  // 503 — бот не настроен: кнопки нет
  const telegram = useQuery({
    queryKey: ['reservation-telegram', token],
    queryFn: () => api<{ url: string }>('core', `${path}/telegram-link`, { auth: false }),
    enabled: !!reservation.data,
    retry: false,
    staleTime: Infinity,
  })
  const [confirmCancel, setConfirmCancel] = useState(false)
  const cancel = useMutation({
    mutationFn: () => api<Reservation>('core', `${path}/cancel`, { method: 'POST', auth: false }),
    onSuccess: (r) => {
      queryClient.setQueryData(key, r)
      setConfirmCancel(false)
    },
    // 409 — статус уже сменился (кассир, планировщик): показываем свежую бронь
    onError: () => queryClient.invalidateQueries({ queryKey: key }),
  })

  const r = reservation.data
  if (!r) return <main className="p-4"><QueryState isLoading={reservation.isLoading} error={reservation.error} onRetry={() => void reservation.refetch()} /></main>

  const lang = i18n.language
  const when = formatDate(r.startsAt, lang, { weekday: 'short', day: 'numeric', month: 'long' })
  const range = `${hhmm(minutesOf(r.startsAt))}–${hhmm(minutesOf(r.endsAt))}`
  const place = `${t(r.zoneId ? 'booking.placeZone' : 'booking.placeTable')} · ${t('booking.guestsN', { n: r.guests })}`
  const again = `/booking?guests=${r.guests}&duration=${Math.round((Date.parse(r.endsAt) - Date.parse(r.startsAt)) / 3_600_000)}`

  if (FINAL.includes(r.status)) return <Ended r={r} when={when} range={range} again={again} />

  const deadline = refundDeadline(r)
  const refundable = Date.now() < deadline
  const depositPaid = r.deposit?.status === 'PAID'
  // ссылку на бота открываем, только если она действительно в Telegram
  const telegramUrl = telegram.data?.url.startsWith('https://t.me/') ? telegram.data.url : null
  const ics = `data:text/calendar;charset=utf-8,${encodeURIComponent(icsFile(r, `Food City · ${t('booking.title')}`))}`

  return (
    <main className="grid gap-3 p-4 pb-10">
      <section className="grid gap-1 rounded-3xl bg-brand p-5 text-cream">
        <p className="text-sm font-bold uppercase text-peach">{t('booking.title')} · {t(`reservationStatus.${r.status}`)}</p>
        <h1 className="text-3xl font-extrabold leading-tight tracking-tight">{when}<br />{range}</h1>
        <p>{place}</p>
      </section>

      {r.status === 'AWAITING_DEPOSIT' && r.deposit && (
        <Link to={`/pay/${r.deposit.paymentId}?token=${encodeURIComponent(token)}&kind=reservation`} className="btn btn-primary min-h-14 text-lg">
          {t('booking.payDeposit', { amount: money(r.deposit.amount) })}
        </Link>
      )}
      {r.preorderToken && (
        <Link to={`/o/${encodeURIComponent(r.preorderToken)}`} className="btn btn-secondary">{t('booking.preorderLink')}</Link>
      )}

      <section aria-label={t('booking.stages')} className="grid gap-3 rounded-2xl bg-white p-4">
        <ol className="grid gap-3">
          {steps(r, t, money, lang).map((s) => (
            <li key={s.key} className="flex items-start gap-3">
              <span aria-hidden="true" className={`flex h-[22px] w-[22px] shrink-0 items-center justify-center rounded-full text-sm font-extrabold text-white ${
                s.state === 'done' ? 'bg-st-ready-ink' : s.state === 'now' ? 'border-[3px] border-brand bg-white' : 'border-2 border-st-new bg-white'}`}>
                {s.state === 'done' ? '✓' : ''}
              </span>
              <span className="flex flex-col">
                <span className={`font-bold ${s.state === 'now' ? 'text-brand' : s.state === 'next' ? 'text-muted' : ''}`}>
                  {s.title}<span className="sr-only"> — {t(`booking.stage.${s.state}`)}</span>
                </span>
                <span className="text-sm text-muted">{s.sub}</span>
              </span>
            </li>
          ))}
        </ol>
      </section>

      {/* ⚠ «Как пройти» и «Позвонить» из эталона — нет адреса и телефона заведения в API */}
      <a href={ics} download="food-city-booking.ics" className="btn btn-secondary min-h-14">{t('booking.calendar')}</a>
      {telegramUrl && <a href={telegramUrl} target="_blank" rel="noopener noreferrer" className="btn border-2 border-brand bg-white text-brand">{t('booking.telegram')}</a>}
      <PushButton subject="reservations" token={token} />

      {CANCELLABLE.includes(r.status) && (
        <div className="mt-4 grid justify-items-center gap-1">
          <button type="button" onClick={() => setConfirmCancel(true)} className="btn font-bold text-st-cancel-ink underline">{t('booking.cancel')}</button>
          {depositPaid && (
            <p className="text-center text-sm text-muted">
              {refundable
                ? t('booking.refundUntil', { at: `${formatDate(new Date(deadline).toISOString(), lang, { day: 'numeric', month: 'long' })} ${hhmm(minutesOf(new Date(deadline).toISOString()))}` })
                : t('booking.noRefund', { h: REFUND_BEFORE_H })}
            </p>
          )}
        </div>
      )}
      {confirmCancel && (
        <Dialog title={t('booking.cancelTitle')} onClose={() => setConfirmCancel(false)} error={cancel.error ? problemText(cancel.error, t) : null}>
          <p>
            {r.deposit?.status === 'UNPAID' || !r.deposit
              ? t('booking.cancelText')
              : refundable ? t('booking.cancelRefund', { amount: money(r.deposit.amount) }) : t('booking.cancelNoRefund', { amount: money(r.deposit.amount), h: REFUND_BEFORE_H })}
          </p>
          {r.preorderToken && <p className="mt-2 text-sm text-muted">{t('booking.cancelPreorder')}</p>}
          <div className="mt-4 flex gap-2">
            <button type="button" onClick={() => setConfirmCancel(false)} className="btn btn-secondary flex-1">{t('booking.keep')}</button>
            <button type="button" onClick={() => cancel.mutate()} disabled={cancel.isPending} className="btn btn-danger flex-1">{t('booking.cancelConfirm')}</button>
          </div>
        </Dialog>
      )}
    </main>
  )
}

function steps(r: Reservation, t: TFunction, money: (m: string) => string, lang: string): Step[] {
  const created = `${formatDate(r.createdAt, lang, { day: 'numeric', month: 'long' })}, ${hhmm(minutesOf(r.createdAt))}`
  const confirmed = r.status === 'CONFIRMED' || r.status === 'SEATED'
  const list: Step[] = [{ key: 'sent', title: t('booking.stageSent'), sub: created, state: 'done' }]
  if (r.deposit) {
    list.push({
      key: 'deposit',
      title: t(r.status === 'AWAITING_DEPOSIT' ? 'booking.stageDepositWait' : 'booking.stageDeposit', { amount: money(r.deposit.amount) }),
      sub: t('booking.stageDepositSub'),
      state: r.status === 'AWAITING_DEPOSIT' ? 'now' : 'done',
    })
  }
  // ⚠ эталон: «обычно в течение [N] мин» — срок подтверждения не задан
  list.push({ key: 'confirm', title: t('booking.stageConfirm'), sub: t('booking.stageConfirmSub'), state: confirmed ? 'done' : r.status === 'PENDING' ? 'now' : 'next' })
  list.push({ key: 'seated', title: t('booking.stageSeated'), sub: t('booking.stageSeatedSub'), state: r.status === 'SEATED' ? 'done' : r.status === 'CONFIRMED' ? 'now' : 'next' })
  return list
}

/** Три конца брони (эталон B05c): что случилось и что с депозитом. */
function Ended({ r, when, range, again }: { r: Reservation; when: string; range: string; again: string }) {
  const { t } = useTranslation()
  const money = useMoney()
  const title = r.status === 'NO_SHOW' ? t('booking.noShowTitle') : r.status === 'CANCELLED' ? t('booking.cancelledTitle') : t('booking.completedTitle')
  const d = r.deposit
  return (
    <main className="grid gap-3 p-4 pb-10">
      <section className={`grid gap-1 rounded-3xl p-5 ${r.status === 'COMPLETED' ? 'bg-st-ready text-st-ready-ink' : 'bg-st-cancel text-st-cancel-ink'}`}>
        <p className="text-sm font-bold uppercase">{t(`reservationStatus.${r.status}`)}</p>
        <h1 className="text-3xl font-extrabold">{title}</h1>
        <p>{when} · {range}{r.status === 'NO_SHOW' && `. ${t('booking.noShowText', { n: NO_SHOW_AFTER_MIN })}`}</p>
        {r.cancelReason && <p className="font-semibold">{t('booking.reason', { reason: r.cancelReason })}</p>}
      </section>
      {d && d.status !== 'UNPAID' && (
        <section className="rounded-2xl bg-white p-4">
          <p className="flex justify-between font-bold"><span>{t('booking.deposit')}</span><span>{money(d.amount)} — {t(`depositStatus.${d.status}`)}</span></p>
          {d.status === 'PAID' && <p className="mt-1 text-sm text-muted">{t('booking.keptRule', { h: REFUND_BEFORE_H })}</p>}
        </section>
      )}
      {r.preorderToken && r.status === 'CANCELLED' && <p className="rounded-2xl bg-white p-4 text-sm">{t('booking.preorderCancelled')}</p>}
      <Link to={again} className="btn btn-primary min-h-14 text-lg">{t('booking.again')}</Link>
    </main>
  )
}
