import type { TFunction } from 'i18next'
import { useState, type ReactNode } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { NavLink } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api } from '../../api/client'
import { problemText } from '../../api/problem'
import { useClaims } from '../../auth/RequireRole'
import { bishkekParts, hhmm } from '../../components/bishkekTime'
import { ReasonDialog } from '../../components/Dialog'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { useMoney } from '../../components/useMoney'
import { useStomp } from '../../ws/useStomp'
import { StaffChatButton } from '../staff/StaffChat'
import { StaffTasksButton } from '../staff/StaffRequests'
import { StaffShell } from '../staff/StaffShell'
import { formatDate, lateMinutes, maskPhone, minutesOf, NO_SHOW_AFTER_MIN, type Reservation } from '../booking/rules'

const bookingsQuery = (date: string) => ({
  queryKey: ['cashier-bookings', date],
  queryFn: () => api<Reservation[]>('core', `/api/cashier/reservations?date=${date}`),
})

const tab = ({ isActive }: { isActive: boolean }) => `btn ${isActive ? 'bg-peach text-brand-dark' : 'text-cream'}`

/** Вкладки кассы «Заказы | Брони · N» (эталон V2-CashierBookings): N — заявки на сегодня, ждущие подтверждения. */
/** Чат и поручения — на всех вкладках кассы, а не только на «Заказах». */
export function CashierStaffButtons() {
  const { role } = useClaims()
  if (role !== 'CASHIER') return null
  return <><StaffChatButton /><StaffTasksButton /></>
}

export function CashierTabs() {
  const { t } = useTranslation()
  const { role } = useClaims()
  const today = useQuery(bookingsQuery(bishkekParts().date))
  const pending = today.data?.filter((r) => r.status === 'PENDING').length ?? 0
  return (
    <nav aria-label={t('cashier.sections')} className="flex flex-wrap gap-1">
      {/* /cashier — только CASHIER; ADMIN видит лишь брони */}
      {role === 'CASHIER' && <NavLink to="/cashier" end className={tab}>{t('cashier.orders')}</NavLink>}
      {role === 'CASHIER' && <NavLink to="/cashier/delivery" className={tab}>{t('delivery.title')}</NavLink>}
      <NavLink to="/cashier/bookings" className={tab}>{t('cashier.bookings')}{pending > 0 && ` · ${pending}`}</NavLink>
    </nav>
  )
}

const BADGE: Record<Reservation['status'], string> = {
  AWAITING_DEPOSIT: 'bg-st-cooking text-st-cooking-ink',
  PENDING: 'bg-st-new text-st-new-ink',
  CONFIRMED: 'bg-peach text-brand-dark',
  SEATED: 'bg-st-ready text-st-ready-ink',
  COMPLETED: 'bg-st-ready text-st-ready-ink',
  CANCELLED: 'bg-st-cancel text-st-cancel-ink',
  NO_SHOW: 'bg-st-cancel text-st-cancel-ink',
}

/** Номер стола или название зоны из ответа брони; id — только если стол или зону уже удалили. */
function placeOf(r: Reservation, t: TFunction, l: ReturnType<typeof useLocalized>): string {
  if (r.zoneId) return r.zoneName ? t('cashier.zoneNamed', { name: l(r.zoneName) }) : t('cashier.zoneId', { id: r.zoneId })
  return r.tableNumber ? t('staff.table', { n: r.tableNumber }) : t('cashier.tableId', { id: r.tableId })
}

function StatusBadge({ r }: { r: Reservation }) {
  const { t } = useTranslation()
  const late = lateMinutes(r)
  return (
    <span className={`w-max rounded-full px-2.5 py-1 text-sm font-semibold ${late ? 'bg-st-cancel text-st-cancel-ink' : BADGE[r.status]}`}>
      {late ? t('cashier.late', { n: late }) : t(`reservationStatus.${r.status}`)}
    </span>
  )
}

/**
 * Касса «Брони» `/cashier/bookings` (ТЗ С5, эталон V2-CashierBookings): брони на день, опоздавшие сверху,
 * карточка заявки: подтвердить, гости пришли, не пришли, отклонить с причиной.
 * ⚠ Схемы этажа и «Другой стол» нет: в API нет координат столов и операции переноса (`move`).
 */
export function CashierBookingsPage() {
  const { t, i18n } = useTranslation()
  const l = useLocalized()
  const queryClient = useQueryClient()
  const [date, setDate] = useState(() => bishkekParts().date)
  const [selectedId, setSelectedId] = useState<number | null>(null)
  // страховка от потерянных событий WS и для «опаздывают N мин»; счётчик вкладки берёт тот же кэш
  const list = useQuery({ ...bookingsQuery(date), refetchInterval: 30_000 })
  const resync = () => void queryClient.invalidateQueries({ queryKey: ['cashier-bookings'] })
  // новая бронь приходит в общий топик кассы (core → order /internal/notify)
  useStomp('/topic/cashier', resync, { onConnect: resync })
  const rows = [...(list.data ?? [])].sort((a, b) => lateMinutes(b) - lateMinutes(a) || Date.parse(a.startsAt) - Date.parse(b.startsAt))
  const selected = rows.find((r) => r.id === selectedId) ?? null

  return (
    <StaffShell
      title={t('cashier.title')}
      actions={
        <>
          <CashierTabs />
          <CashierStaffButtons />
          {/* та же форма, что у гостя; кассир подтверждает заявку здесь сразу после отправки */}
          <a href="/booking" target="_blank" rel="noopener" className="btn bg-cream text-brand">{t('cashier.phoneBooking')}</a>
        </>
      }
    >
      <div className="grid gap-4 p-4 lg:grid-cols-[3fr_2fr] lg:p-8">
        <section aria-labelledby="bookings-title">
          {/* заголовок с датой словами слева, выбор даты справа — по нижнему краю, без «ступеньки» */}
          <div className="flex flex-wrap items-end gap-3">
            <div className="mr-auto">
              <h2 id="bookings-title" className="text-2xl font-semibold">{t('cashier.bookingsDay')}</h2>
              <p className="text-muted">{formatDate(date, i18n.language, { weekday: 'long', day: 'numeric', month: 'long' })}</p>
            </div>
            <label className="font-medium">{t('cashier.date')}
              <input type="date" value={date} onChange={(e) => e.target.value && setDate(e.target.value)} className="field mt-1" />
            </label>
          </div>
          <QueryState isLoading={list.isLoading} error={list.error} onRetry={() => void list.refetch()} />
          {list.data?.length === 0 && <p className="mt-3 text-muted">{t('cashier.noBookings')}</p>}
          {rows.length > 0 && (
            <div className="mt-3 overflow-x-auto rounded-2xl bg-white">
              <table className="w-full text-left">
                <thead className="border-b border-st-new text-sm text-muted">
                  <tr>
                    <th scope="col" className="p-3">{t('cashier.time')}</th>
                    <th scope="col" className="p-3">{t('cashier.place')}</th>
                    <th scope="col" className="p-3">{t('cashier.guest')}</th>
                    <th scope="col" className="p-3">{t('cashier.guests')}</th>
                    <th scope="col" className="p-3">{t('cashier.status')}</th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((r) => (
                    <tr key={r.id} className={`border-b border-cream ${r.id === selectedId ? 'bg-cream' : ''}`}>
                      <td className="p-3 font-semibold tabular-nums">
                        <button type="button" aria-pressed={r.id === selectedId} onClick={() => setSelectedId(r.id)} className="min-h-11 underline decoration-dotted">
                          {r.status === 'AWAITING_DEPOSIT' ? '—' : hhmm(minutesOf(r.startsAt))}
                          <span className="sr-only"> · {r.name}</span>
                        </button>
                      </td>
                      <td className="p-3">{placeOf(r, t, l)}</td>
                      <td className="p-3">{r.name}, <span className="tabular-nums">{maskPhone(r.phone)}</span></td>
                      <td className="p-3 tabular-nums">{r.guests}</td>
                      <td className="p-3"><StatusBadge r={r} /></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          <p className="mt-2 text-sm text-muted">{t('cashier.noShowAuto', { n: NO_SHOW_AFTER_MIN })}</p>
        </section>
        <section aria-label={selected ? t('cashier.bookingTitle', { time: hhmm(minutesOf(selected.startsAt)), place: placeOf(selected, t, l) }) : t('cashier.selectBooking')}>
          {selected ? <BookingDetail key={selected.id} r={selected} /> : <p className="text-muted">{t('cashier.selectBooking')}</p>}
        </section>
      </div>
    </StaffShell>
  )
}

function BookingDetail({ r }: { r: Reservation }) {
  const { t, i18n } = useTranslation()
  const l = useLocalized()
  const money = useMoney()
  const queryClient = useQueryClient()
  const [rejecting, setRejecting] = useState(false)
  const action = useMutation({
    mutationFn: ({ op, reason }: { op: 'confirm' | 'seat' | 'no-show' | 'cancel'; reason?: string }) =>
      api<Reservation>('core', `/api/cashier/reservations/${r.id}/${op}`, { method: 'POST', body: reason ? JSON.stringify({ reason }) : undefined }),
    onSuccess: () => setRejecting(false),
    // и после ошибки: 409 «статус уже другой» — список устарел
    onSettled: () => queryClient.invalidateQueries({ queryKey: ['cashier-bookings'] }),
  })
  const started = Date.now() >= Date.parse(r.startsAt)
  const open = r.status === 'AWAITING_DEPOSIT' || r.status === 'PENDING' || r.status === 'CONFIRMED'
  const field = (k: string, v: ReactNode) => (
    <div className="grid grid-cols-[7rem_1fr] gap-2 border-b border-cream py-2"><dt className="text-muted">{k}</dt><dd className="font-semibold">{v}</dd></div>
  )

  return (
    <article className="rounded-2xl bg-white p-6">
      <h2 className="text-xl font-semibold">{t('cashier.bookingTitle', { time: hhmm(minutesOf(r.startsAt)), place: placeOf(r, t, l) })}</h2>
      <div className="mt-2"><StatusBadge r={r} /></div>
      <dl className="mt-3">
        {field(t('cashier.guest'), <>{r.name}, <a href={`tel:${r.phone}`} className="tabular-nums">{r.phone}</a></>)}
        {field(t('cashier.guests'), r.occasion ? `${r.guests} · ${t('cashier.occasion', { occasion: r.occasion })}` : r.guests)}
        {field(t('cashier.time'), `${hhmm(minutesOf(r.startsAt))}–${hhmm(minutesOf(r.endsAt))}, ${formatDate(r.startsAt, i18n.language, { weekday: 'short', day: 'numeric' })}`)}
        {field(t('cashier.preorder'), r.preorderToken ? <a href={`/o/${encodeURIComponent(r.preorderToken)}`} target="_blank" rel="noopener" className="text-brand underline">{t('cashier.preorderOpen')}</a> : t('cashier.preorderNone'))}
        {field(t('cashier.deposit'), r.deposit ? `${money(r.deposit.amount)} · ${t(`depositStatus.${r.deposit.status}`)}` : t('cashier.depositNone'))}
      </dl>
      {r.comment && <p className="mt-3 italic">{t('cashier.comment')}: «{r.comment}»</p>}
      {r.cancelReason && <p className="mt-3">{t('booking.reason', { reason: r.cancelReason })}</p>}

      {action.error && !rejecting && <p role="alert" className="mt-3 rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(action.error, t)}</p>}
      <div className="mt-4 flex flex-wrap gap-2">
        {r.status === 'PENDING' && <button type="button" disabled={action.isPending} onClick={() => action.mutate({ op: 'confirm' })} className="btn btn-primary min-h-12">{t('cashier.confirm')}</button>}
        {r.status === 'CONFIRMED' && <button type="button" disabled={action.isPending} onClick={() => action.mutate({ op: 'seat' })} className="btn btn-ok min-h-12">{t('cashier.seat')}</button>}
        {r.status === 'CONFIRMED' && started && <button type="button" disabled={action.isPending} onClick={() => action.mutate({ op: 'no-show' })} className="btn btn-secondary min-h-12">{t('cashier.noShow')}</button>}
        {open && <button type="button" onClick={() => { action.reset(); setRejecting(true) }} className="btn btn-secondary min-h-12">{t('cashier.reject')}</button>}
      </div>
      {r.status === 'AWAITING_DEPOSIT' && <p className="mt-2 text-sm text-muted">{t('cashier.waitDeposit')}</p>}
      {open && <p className="mt-2 text-sm text-muted">{t('cashier.rejectHint')}</p>}
      {rejecting && (
        <ReasonDialog
          title={t('cashier.rejectTitle', { name: r.name })}
          required
          busy={action.isPending}
          error={action.error ? new Error(problemText(action.error, t)) : null}
          onSubmit={(reason) => action.mutate({ op: 'cancel', reason })}
          onClose={() => setRejecting(false)}
        />
      )}
    </article>
  )
}
