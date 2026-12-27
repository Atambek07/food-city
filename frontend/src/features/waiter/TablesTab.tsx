import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'
import { Dialog } from '../../components/Dialog'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { useMoney } from '../../components/useMoney'
import { minutesSince, PAY_METHODS } from '../staff/roles'
import { withRegister } from '../staff/cashRegister'
import { resolveTableToken } from '../staff/StaffOrderForm'

type Visit = OrderSchemas['VisitSummary']
type VisitDetail = OrderSchemas['VisitDetail']
type Status = Visit['status']

// статус текстом и цветом: цвет никогда не единственный признак
const STATUS_STYLE: Record<Status, string> = {
  OPEN: 'bg-st-new text-st-new-ink',
  SERVING: 'bg-st-cooking text-st-cooking-ink',
  BILL_REQUESTED: 'bg-st-cancel text-st-cancel-ink',
  PAID: 'bg-st-ready text-st-ready-ink',
  CLEANING: 'bg-st-new text-st-new-ink',
  CLOSED: 'bg-st-new text-st-new-ink',
}

/**
 * Столы зала (ТЗ v1.0 §6.3, сценарий С1): незакрытые столы, «Открыть стол», карточка стола со счётом и действиями
 * по статусу. Заказ на стол оформляется во вкладке «Заказ за гостя» — он сам попадёт в визит стола.
 */
export function TablesTab({ onAddOrder }: { onAddOrder: (tableNumber: string) => void }) {
  const { t } = useTranslation()
  const money = useMoney()
  const visits = useQuery({ queryKey: ['visits'], queryFn: () => api<Visit[]>('order', '/api/visits'), refetchInterval: 30_000 })
  // открыть стол можно только на смене (сервер ответит 409) — вне смены кнопка спокойная и с подсказкой
  const shift = useQuery({ queryKey: ['shift', 'me'], queryFn: () => api<OrderSchemas['MyShifts']>('order', '/api/staff/shifts/me') })
  const onShift = shift.data?.current?.status === 'ON_SHIFT'
  const [opening, setOpening] = useState(false)
  const [selected, setSelected] = useState<number | null>(null)
  const list = visits.data ?? []
  return (
    <>
      <button type="button" disabled={!onShift} onClick={() => setOpening(true)} className={`btn mb-2 min-h-13 w-full text-lg ${onShift ? 'btn-primary' : 'btn-secondary'}`}>{t('visit.open')}</button>
      {!onShift && shift.data && <p className="mb-4 text-sm text-muted">{t(shift.data.current ? 'visit.onBreakHint' : 'visit.startShiftHint')}</p>}
      {onShift && <div className="mb-2" />}
      <QueryState isLoading={visits.isLoading} error={visits.error} onRetry={() => void visits.refetch()} />
      {visits.data && list.length === 0 && <p className="text-muted">{t('visit.empty')}</p>}
      <ul className="grid gap-3 sm:grid-cols-2">
        {list.map((v) => (
          <li key={v.id}>
            <button type="button" onClick={() => setSelected(v.id)} className="press w-full rounded-2xl bg-white p-4 text-left">
              <div className="flex items-center gap-2">
                <span className="ticket text-xl font-semibold tabular-nums">{v.tableNumber}</span>
                <span className={`rounded-full px-2 py-0.5 text-sm font-semibold ${STATUS_STYLE[v.status]}`}>{t(`visit.status.${v.status}`)}</span>
                {!v.mine && <span className="text-sm text-muted">{t('visit.colleague')}</span>}
              </div>
              <p className="mt-2 flex justify-between text-sm text-muted">
                <span>{v.guests ? t('visit.guests', { n: v.guests }) : t('visit.guestsUnknown')} · {t('staff.minutes', { n: minutesSince(v.openedAt) })}</span>
                <span className="font-semibold text-ink tabular-nums">{v.ordersCount > 0 ? money(v.amountDue) : '—'}</span>
              </p>
            </button>
          </li>
        ))}
      </ul>
      {opening && <OpenVisitDialog onClose={() => setOpening(false)} onOpened={(id) => { setOpening(false); setSelected(id) }} />}
      {selected != null && <VisitDialog id={selected} onClose={() => setSelected(null)} onAddOrder={(table) => { setSelected(null); onAddOrder(table) }} />}
    </>
  )
}

function OpenVisitDialog({ onClose, onOpened }: { onClose: () => void; onOpened: (id: number) => void }) {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const [table, setTable] = useState('')
  const [guests, setGuests] = useState('')
  const open = useMutation({
    mutationFn: async () => {
      const tableQrToken = await resolveTableToken(table)
      return api<VisitDetail>('order', '/api/visits', { method: 'POST', body: JSON.stringify({ tableQrToken, guests: guests ? Number(guests) : null }) })
    },
    onSuccess: (detail) => {
      void queryClient.invalidateQueries({ queryKey: ['visits'] })
      onOpened(detail.visit.id)
    },
  })
  return (
    <Dialog title={t('visit.open')} onClose={onClose} error={open.error}>
      <form className="grid gap-3" onSubmit={(e) => { e.preventDefault(); open.mutate() }}>
        <label className="font-medium">{t('waiter.tableNumber')}
          <input value={table} onChange={(e) => setTable(e.target.value)} required placeholder="1-07" autoComplete="off" className="field mt-1" />
        </label>
        <label className="font-medium">{t('visit.guestsLabel')}
          <input value={guests} onChange={(e) => setGuests(e.target.value)} type="number" inputMode="numeric" min={1} max={100} className="field mt-1" />
        </label>
        <button type="submit" disabled={open.isPending} className="btn btn-primary min-h-13">{t('visit.openSubmit')}</button>
      </form>
    </Dialog>
  )
}

function VisitDialog({ id, onClose, onAddOrder }: { id: number; onClose: () => void; onAddOrder: (tableNumber: string) => void }) {
  const { t } = useTranslation()
  const l = useLocalized()
  const money = useMoney()
  const queryClient = useQueryClient()
  const detail = useQuery({ queryKey: ['visits', id], queryFn: () => api<VisitDetail>('order', `/api/visits/${id}`) })
  const act = useMutation({
    mutationFn: ({ path, body }: { path: string; body?: unknown }) =>
      api<VisitDetail>('order', `/api/visits/${id}/${path}`, { method: 'POST', body: body ? JSON.stringify(body) : undefined }),
    onSuccess: (next) => {
      queryClient.setQueryData(['visits', id], next)
      void queryClient.invalidateQueries({ queryKey: ['visits'], exact: true })
      if (next.visit.status === 'CLOSED') onClose()
    },
  })
  const v = detail.data?.visit
  const busy = act.isPending
  // R3b: неподанные курсы стола (подзаказы HELD) — по кнопке на курс, по порядку
  const heldCourses = [...new Set((detail.data?.orders ?? []).flatMap((o) => o.venueOrders ?? [])
    .filter((x) => x.status === 'HELD').map((x) => x.course))].sort()
  return (
    <Dialog title={v ? t('staff.table', { n: v.tableNumber }) : t('visit.title')} onClose={onClose} error={act.error}>
      <QueryState isLoading={detail.isLoading} error={detail.error} onRetry={() => void detail.refetch()} />
      {detail.data && v && (
        <div className="grid gap-4">
          <p className="flex items-center gap-2">
            <span className={`rounded-full px-2 py-0.5 text-sm font-semibold ${STATUS_STYLE[v.status]}`}>{t(`visit.status.${v.status}`)}</span>
            <span className="text-sm text-muted">{v.guests ? t('visit.guests', { n: v.guests }) : t('visit.guestsUnknown')}</span>
          </p>
          {detail.data.orders.length === 0 ? (
            <p className="text-muted">{t('visit.noOrders')}</p>
          ) : (
            <>
              <ul>
                {detail.data.byVenue.map((x) => (
                  <li key={x.venueId} className="flex justify-between py-1"><span>{l(x.venueName)}</span><span className="tabular-nums">{money(x.amount)}</span></li>
                ))}
              </ul>
              <ul className="grid gap-1 text-sm text-muted">
                {detail.data.orders.map((o) => (
                  <li key={o.id} className="flex justify-between">
                    <span>{o.number} · {t(`orderStatus.${o.status}`, { defaultValue: o.status })}</span>
                    <span className="tabular-nums">{money(o.total)} · {o.paymentStatus === 'PAID' ? t('staff.paid') : t('staff.unpaid')}</span>
                  </li>
                ))}
              </ul>
              <p className="flex justify-between border-t border-ink/10 pt-2 text-lg font-semibold">
                <span>{t('visit.due')}</span><span className="tabular-nums">{money(v.amountDue)}</span>
              </p>
            </>
          )}
          {/* действия по статусу, крупные, внизу — под большой палец */}
          <div className="grid gap-2">
            {heldCourses.map((course) => (
              <button key={course} type="button" disabled={busy} onClick={() => act.mutate({ path: 'fire', body: { course } })} className="btn btn-primary min-h-12">
                {t('course.fire', { n: course })}
              </button>
            ))}
            {(v.status === 'OPEN' || v.status === 'SERVING' || v.status === 'BILL_REQUESTED' || v.status === 'PAID') && (
              <button type="button" onClick={() => onAddOrder(v.tableNumber)} className="btn btn-secondary min-h-12">{t('visit.addOrder')}</button>
            )}
            {v.status === 'SERVING' && (
              <button type="button" disabled={busy} onClick={() => act.mutate({ path: 'request-bill' })} className="btn btn-secondary min-h-12">{t('visit.requestBill')}</button>
            )}
            {(v.status === 'SERVING' || v.status === 'BILL_REQUESTED') && Number(v.amountDue) > 0 && (
              <div role="group" aria-label={t('visit.payAll')} className="grid grid-cols-3 gap-2">
                {/* денежное действие подписано явно: кнопка способа = «гость заплатил всю сумму» */}
                <p className="col-span-3 text-sm font-semibold">{t('visit.payAll')} · <span className="tabular-nums">{money(v.amountDue)}</span></p>
                {PAY_METHODS.map((method) => (
                  <button key={method} type="button" disabled={busy} onClick={() => act.mutate({ path: 'pay', body: withRegister({ method }) })} className="btn btn-primary min-h-12">
                    {t(`payMethod.${method}`)}
                  </button>
                ))}
              </div>
            )}
            {(v.status === 'SERVING' || v.status === 'BILL_REQUESTED') && Number(v.amountDue) > 0 && (
              <PartPayment visitId={id} due={v.amountDue} onPaid={(next) => {
                queryClient.setQueryData(['visits', id], next)
                void queryClient.invalidateQueries({ queryKey: ['visits'], exact: true })
              }} />
            )}
            {(v.status === 'PAID' || (v.status === 'OPEN' && detail.data.orders.length === 0)) && (
              <button type="button" disabled={busy} onClick={() => act.mutate({ path: 'release' })} className="btn btn-ok min-h-12">{t('visit.release')}</button>
            )}
            {v.status === 'CLEANING' && (
              <button type="button" disabled={busy} onClick={() => act.mutate({ path: 'cleaned' })} className="btn btn-ok min-h-12">{t('visit.cleaned')}</button>
            )}
          </div>
        </div>
      )}
    </Dialog>
  )
}

type PaymentResult = { detail: VisitDetail; accepted: number | string; change: number | string }

/**
 * Оплата частями (R4a, ТЗ v1.0 §6.7): каждый гость платит свою сумму своим способом; для наличных — «получено»
 * и сдача. Ключ попытки живёт до успеха: повтор после обрыва сети не спишет деньги второй раз.
 */
function PartPayment({ visitId, due, onPaid }: { visitId: number; due: string; onPaid: (next: VisitDetail) => void }) {
  const { t } = useTranslation()
  const money = useMoney()
  const [open, setOpen] = useState(false)
  const [method, setMethod] = useState<(typeof PAY_METHODS)[number]>('CASH')
  const [amount, setAmount] = useState('')
  const [received, setReceived] = useState('')
  const [key, setKey] = useState(() => crypto.randomUUID())
  const [change, setChange] = useState<string | null>(null)
  const pay = useMutation({
    mutationFn: () => api<PaymentResult>('order', `/api/visits/${visitId}/payments`, {
      method: 'POST',
      headers: { 'Idempotency-Key': key },
      body: JSON.stringify(withRegister({ method, amount: amount || null, received: method === 'CASH' && received ? received : null })),
    }),
    onSuccess: (result) => {
      setKey(crypto.randomUUID())
      setAmount('')
      setReceived('')
      setChange(Number(result.change) > 0 ? String(result.change) : null)
      onPaid(result.detail)
    },
  })
  const sum = Number(amount || due)
  const localChange = method === 'CASH' && received ? Number(received) - sum : 0
  if (!open) {
    return <button type="button" onClick={() => setOpen(true)} className="btn btn-secondary min-h-12">{t('partPay.parts')}</button>
  }
  return (
    <form className="grid gap-2 rounded-xl border border-ink/10 p-3" onSubmit={(e) => { e.preventDefault(); pay.mutate() }}>
      <p className="font-semibold">{t('partPay.parts')} · {t('visit.due')} <span className="tabular-nums">{money(due)}</span></p>
      <div role="group" aria-label={t('partPay.method')} className="grid grid-cols-3 gap-2">
        {PAY_METHODS.map((m) => (
          <button key={m} type="button" aria-pressed={method === m} onClick={() => setMethod(m)} className={`btn min-h-11 ${method === m ? 'btn-primary' : 'btn-secondary'}`}>{t(`payMethod.${m}`)}</button>
        ))}
      </div>
      <label className="font-medium">{t('partPay.amount')}
        <input value={amount} onChange={(e) => setAmount(e.target.value)} inputMode="decimal" placeholder={due} className="field mt-1 tabular-nums" />
      </label>
      {method === 'CASH' && (
        <label className="font-medium">{t('partPay.received')}
          <input value={received} onChange={(e) => setReceived(e.target.value)} inputMode="decimal" className="field mt-1 tabular-nums" />
        </label>
      )}
      {localChange > 0 && <p className="text-lg font-semibold tabular-nums">{t('partPay.change')}: {money(localChange.toFixed(2))}</p>}
      {pay.error && <p role="alert" className="rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{pay.error.message}</p>}
      {change && <p role="status" className="rounded-xl bg-st-ready p-3 font-semibold text-st-ready-ink">{t('partPay.giveChange', { change: money(change) })}</p>}
      <button type="submit" disabled={pay.isPending || localChange < 0} className="btn btn-primary min-h-12">
        {t('partPay.accept', { amount: money(sum.toFixed(2)) })}
      </button>
    </form>
  )
}
