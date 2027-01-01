import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'
import { Dialog } from '../../components/Dialog'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { useMoney } from '../../components/useMoney'
import { decimalInput, splitEqually } from '../menu/money'
import { minutesSince, PAY_METHODS } from '../staff/roles'
import { useCashAccepted, withRegister } from '../staff/cashRegister'
import { resolveTableToken } from '../staff/StaffOrderForm'
import { useColleagues } from '../staff/StaffRequests'
import { problemText } from '../../api/problem'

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
  const mine = useQuery({
    queryKey: ['assignments', shift.data?.current?.id],
    queryFn: () => api<string[]>('order', '/api/staff/assignments/me'),
    enabled: !!shift.data?.current,
    refetchInterval: 30_000,
  })
  const [opening, setOpening] = useState<string | null>(null)
  const [selected, setSelected] = useState<number | null>(null)
  const list = visits.data ?? []
  return (
    <>
      <button type="button" disabled={!onShift} onClick={() => setOpening('')} className={`btn mb-2 min-h-13 w-full text-lg ${onShift ? 'btn-primary' : 'btn-secondary'}`}>{t('visit.open')}</button>
      {!onShift && shift.data && <p className="mb-4 text-sm text-muted">{t(shift.data.current ? 'visit.onBreakHint' : 'visit.startShiftHint')}</p>}
      {onShift && <div className="mb-2" />}
      <QueryState isLoading={mine.isLoading} error={mine.error} onRetry={() => void mine.refetch()} />
      {!!mine.data?.length && (
        <section className="mb-4 rounded-2xl bg-white p-4">
          <h2 className="font-semibold">{t('assignment.mine')}</h2>
          <ul className="mt-2 flex flex-wrap gap-3">
            {mine.data.map(number => (
              <li key={number} className="flex min-h-12 items-center gap-2">
                <strong>{number}</strong>
                {visits.isSuccess && !list.some(v => v.tableNumber === number) && (
                  <button type="button" disabled={!onShift} className="btn btn-secondary min-h-12"
                    aria-label={t('visit.openSubmit') + ' ' + number} onClick={() => setOpening(number)}>{t('visit.openSubmit')}</button>
                )}
              </li>
            ))}
          </ul>
        </section>
      )}
      <QueryState isLoading={visits.isLoading} error={visits.error} onRetry={() => void visits.refetch()} />
      {visits.data && list.length === 0 && <p className="text-muted">{t('visit.empty')}</p>}
      <ul className="grid gap-3 sm:grid-cols-2">
        {list.map((v) => (
          <li key={v.id}>
            <button type="button" onClick={() => setSelected(v.id)} className="press w-full rounded-2xl bg-white p-4 text-left">
              <div className="flex flex-wrap items-center gap-2">
                <span className="ticket text-xl font-semibold tabular-nums">{v.tableNumber}</span>
                <span className={`rounded-full px-2 py-0.5 text-sm font-semibold ${STATUS_STYLE[v.status]}`}>{t(`visit.status.${v.status}`)}</span>
                {v.coverFor && <span className="wrap-anywhere font-semibold text-brand">{t('breakCover.label', { name: v.coverFor })}</span>}
                {!v.mine && !v.coverFor && <span className="text-sm text-muted">{t('visit.colleague')}</span>}
              </div>
              <p className="mt-2 flex justify-between text-sm text-muted">
                <span>{v.guests ? t('visit.guests', { n: v.guests }) : t('visit.guestsUnknown')} · {t('staff.minutes', { n: minutesSince(v.openedAt) })}</span>
                <span className="font-semibold text-ink tabular-nums">{v.ordersCount > 0 ? money(v.amountDue) : '—'}</span>
              </p>
            </button>
          </li>
        ))}
      </ul>
      {opening !== null && <OpenVisitDialog initialTable={opening} onClose={() => setOpening(null)} onOpened={(id) => { setOpening(null); setSelected(id) }} />}
      {selected != null && <VisitDialog id={selected} onClose={() => setSelected(null)} onAddOrder={(table) => { setSelected(null); onAddOrder(table) }} />}
    </>
  )
}

function OpenVisitDialog({ initialTable, onClose, onOpened }: { initialTable: string; onClose: () => void; onOpened: (id: number) => void }) {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const [table, setTable] = useState(initialTable)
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
  const cashAccepted = useCashAccepted()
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
              <RushToggles visitId={id} orders={detail.data.orders} />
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
                {/* три равных способа — не три бордовых «главных» кнопки; наличные без открытой кассы сдать некуда */}
                {PAY_METHODS.map((method) => (
                  <button key={method} type="button" disabled={busy || (method === 'CASH' && !cashAccepted)} onClick={() => act.mutate({ path: 'pay', body: withRegister({ method }) })} className="btn min-h-12 bg-white text-brand ring-2 ring-brand disabled:ring-ink/20 disabled:text-muted">
                    {t(`payMethod.${method}`)}
                  </button>
                ))}
              </div>
            )}
            {(v.status === 'SERVING' || v.status === 'BILL_REQUESTED') && Number(v.amountDue) > 0 && (
              <PartPayment visitId={id} due={v.amountDue} orders={detail.data.orders} onPaid={(next) => {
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
            {v.mine && v.status !== 'CLOSED' && <Handover visitId={id} />}
            {v.status !== 'CLEANING' && v.status !== 'CLOSED' && (
              <MoveMerge visitId={id} onDone={(next) => {
                queryClient.setQueryData(['visits', id], next)
                void queryClient.invalidateQueries({ queryKey: ['visits'], exact: true })
              }} />
            )}
          </div>
        </div>
      )}
    </Dialog>
  )
}

/** Передать стол коллеге (R5a): стол сменит ответственного, только когда коллега подтвердит. */
function Handover({ visitId }: { visitId: number }) {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const [open, setOpen] = useState(false)
  const [to, setTo] = useState('')
  const [text, setText] = useState('')
  const colleagues = useColleagues(open)
  const send = useMutation({
    mutationFn: () => api<OrderSchemas['StaffRequestView']>('order', '/api/staff/requests', {
      method: 'POST', body: JSON.stringify({ type: 'HANDOVER', visitId, toUserId: Number(to), text: text || null }),
    }),
    onSuccess: () => {
      setOpen(false)
      return queryClient.invalidateQueries({ queryKey: ['staffRequests'] })
    },
  })
  if (!open) {
    return (
      <>
        <button type="button" onClick={() => { send.reset(); setOpen(true) }} className="btn btn-secondary min-h-12">{t('requests.handover')}</button>
        {send.data && <p role="status" className="rounded-xl bg-st-ready p-3 text-st-ready-ink">{t('requests.handoverSent', { name: send.data.toName })}</p>}
      </>
    )
  }
  return (
    <form className="grid gap-2 rounded-xl border border-ink/10 p-3" onSubmit={(e) => { e.preventDefault(); send.mutate() }}>
      <label className="font-medium">{t('requests.handoverTo')}
        <select required value={to} onChange={(e) => setTo(e.target.value)} className="field mt-1">
          <option value="">{t('visit.mergeChoose')}</option>
          {(colleagues.data ?? []).map((c) => <option key={c.userId} value={c.userId}>{c.name}</option>)}
        </select>
      </label>
      {colleagues.data && colleagues.data.length === 0 && <p className="text-sm text-muted">{t('requests.noColleagues')}</p>}
      <label className="font-medium">{t('requests.textLabel')}
        <input value={text} onChange={(e) => setText(e.target.value)} maxLength={500} className="field mt-1" />
      </label>
      {send.error && <p role="alert" className="rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(send.error, t)}</p>}
      <div className="flex gap-2">
        <button type="button" onClick={() => setOpen(false)} className="btn btn-secondary min-h-12">{t('staff.back')}</button>
        <button type="submit" disabled={send.isPending} className="btn btn-primary min-h-12 flex-1">{t('requests.handoverSend')}</button>
      </div>
    </form>
  )
}

const RUSHABLE = ['SCHEDULED', 'HELD', 'NEW', 'COOKING']

/** «Срочно» (R3c, ТЗ v1.0 §6.6): подзаказ, который ещё ждёт или готовится, кухня увидит первым. */
function RushToggles({ visitId, orders }: { visitId: number; orders: VisitDetail['orders'] }) {
  const { t } = useTranslation()
  const l = useLocalized()
  const queryClient = useQueryClient()
  const rush = useMutation({
    mutationFn: ({ id, value }: { id: number; value: boolean }) =>
      api('order', `/api/staff/venue-orders/${id}/rush`, { method: 'POST', body: JSON.stringify({ rush: value }) }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['visits', visitId] }),
  })
  const parts = orders.flatMap((o) => (o.venueOrders ?? []).filter((vo) => RUSHABLE.includes(vo.status)).map((vo) => ({ order: o, vo })))
  if (parts.length === 0) return null
  return (
    <div className="grid gap-1">
      {parts.map(({ order, vo }) => (
        // строка «заказ · точка» и отдельный переключатель — раньше обе подписи были в одной кнопке и переносились кашей
        <div key={vo.id} className="flex items-center justify-between gap-3">
          <span className="text-sm"><span className="font-semibold tabular-nums">{order.number}</span> · {l(vo.venueName)}</span>
          <button type="button" aria-pressed={!!vo.rush} aria-label={`${vo.rush ? t('visit.rushOn') : t('visit.rush')} · ${order.number} · ${l(vo.venueName)}`} disabled={rush.isPending}
            onClick={() => rush.mutate({ id: vo.id, value: !vo.rush })}
            className={`btn min-h-11 shrink-0 px-4 ${vo.rush ? 'bg-st-cancel-ink text-white' : 'btn-secondary'}`}>
            {vo.rush ? t('visit.rushOn') : t('visit.rush')}
          </button>
        </div>
      ))}
      {rush.error && <p role="alert" className="rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(rush.error, t)}</p>}
    </div>
  )
}

/**
 * Пересадка и объединение (R2, ТЗ v1.0 §6.3): «Пересадить» — за свободный стол по номеру; «Присоединить стол» —
 * заказы другого стола зала переходят в этот счёт, тот стол освобождается.
 */
function MoveMerge({ visitId, onDone }: { visitId: number; onDone: (next: VisitDetail) => void }) {
  const { t } = useTranslation()
  const [mode, setMode] = useState<'move' | 'merge' | null>(null)
  const [table, setTable] = useState('')
  const [source, setSource] = useState('')
  const visits = useQuery({ queryKey: ['visits'], queryFn: () => api<Visit[]>('order', '/api/visits'), enabled: mode === 'merge' })
  const others = (visits.data ?? []).filter((x) => x.id !== visitId && x.status !== 'CLEANING' && x.status !== 'CLOSED')
  const run = useMutation({
    mutationFn: async () => mode === 'move'
      ? api<VisitDetail>('order', `/api/visits/${visitId}/move`, { method: 'POST', body: JSON.stringify({ tableQrToken: await resolveTableToken(table) }) })
      : api<VisitDetail>('order', `/api/visits/${visitId}/merge`, { method: 'POST', body: JSON.stringify({ sourceVisitId: Number(source) }) }),
    onSuccess: (next) => {
      setMode(null)
      setTable('')
      setSource('')
      onDone(next)
    },
  })
  const toggle = (next: 'move' | 'merge') => {
    run.reset()
    setMode(mode === next ? null : next)
  }
  return (
    <div className="grid gap-2">
      <div className="grid grid-cols-2 gap-2">
        <button type="button" aria-expanded={mode === 'move'} onClick={() => toggle('move')} className="btn btn-secondary min-h-12">{t('visit.move')}</button>
        <button type="button" aria-expanded={mode === 'merge'} onClick={() => toggle('merge')} className="btn btn-secondary min-h-12">{t('visit.merge')}</button>
      </div>
      {mode && (
        <form className="grid gap-2 rounded-xl border border-ink/10 p-3" onSubmit={(e) => { e.preventDefault(); run.mutate() }}>
          {mode === 'move' ? (
            <label className="font-medium">{t('visit.moveTo')}
              <input required value={table} onChange={(e) => setTable(e.target.value)} placeholder="1-08" className="field mt-1" />
            </label>
          ) : (
            <label className="font-medium">{t('visit.mergeFrom')}
              <select required value={source} onChange={(e) => setSource(e.target.value)} className="field mt-1">
                <option value="">{t('visit.mergeChoose')}</option>
                {others.map((x) => <option key={x.id} value={x.id}>{t('staff.table', { n: x.tableNumber })}</option>)}
              </select>
            </label>
          )}
          {mode === 'merge' && visits.data && others.length === 0 && <p className="text-sm text-muted">{t('visit.mergeNone')}</p>}
          {run.error && <p role="alert" className="rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(run.error, t)}</p>}
          <button type="submit" disabled={run.isPending} className="btn btn-primary min-h-12">{t(mode === 'move' ? 'visit.moveSubmit' : 'visit.mergeSubmit')}</button>
        </form>
      )}
    </div>
  )
}

type PaymentResult = { detail: VisitDetail; accepted: number | string; change: number | string }

/**
 * Оплата частями (R4a, ТЗ v1.0 §6.7): каждый гость платит свою сумму своим способом; для наличных — «получено»
 * и сдача. Ключ попытки живёт до успеха: повтор после обрыва сети не спишет деньги второй раз.
 */
function PartPayment({ visitId, due, orders, onPaid }: {
  visitId: number
  due: string
  orders: VisitDetail['orders']
  onPaid: (next: VisitDetail) => void
}) {
  const { t } = useTranslation()
  const l = useLocalized()
  const money = useMoney()
  const [people, setPeople] = useState('')
  const [picked, setPicked] = useState<Set<string>>(new Set())
  // R2 «разделить счёт»: позиции неоплаченных заказов (без отменённых подзаказов) — гость отмечает своё
  const items = orders.filter((o) => o.paymentStatus !== 'PAID').flatMap((o) => (o.venueOrders ?? [])
    .filter((vo) => vo.status !== 'CANCELLED')
    .flatMap((vo) => (vo.items ?? []).map((item, i) => ({ key: `${vo.id}-${item.id ?? i}`, item }))))
  const pick = (key: string) => {
    const next = new Set(picked)
    if (next.has(key)) next.delete(key)
    else next.add(key)
    setPicked(next)
    const sum = items.filter((x) => next.has(x.key)).reduce((acc, x) => acc + Number(x.item.lineTotal), 0)
    setAmount(sum > 0 ? Math.min(sum, Number(due)).toFixed(2) : '')
  }
  const [open, setOpen] = useState(false)
  const cashAccepted = useCashAccepted()
  const [method, setMethod] = useState<(typeof PAY_METHODS)[number]>(cashAccepted ? 'CASH' : 'CARD')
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
      setPicked(new Set())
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
          <button key={m} type="button" aria-pressed={method === m} disabled={m === 'CASH' && !cashAccepted} onClick={() => setMethod(m)} className={`btn min-h-11 ${method === m ? 'btn-primary' : 'btn-secondary'}`}>{t(`payMethod.${m}`)}</button>
        ))}
      </div>
      <div className="flex items-end gap-2">
        <label className="flex-1 font-medium">{t('partPay.equally')}
          <input value={people} onChange={(e) => setPeople(e.target.value)} inputMode="numeric" placeholder="2" className="field mt-1 tabular-nums" />
        </label>
        <button type="button" disabled={!(Number(people) >= 2)} onClick={() => { setPicked(new Set()); setAmount(splitEqually(due, Number(people))) }} className="btn btn-secondary min-h-11">{t('partPay.split')}</button>
      </div>
      {items.length > 1 && (
        <fieldset className="grid gap-1">
          <legend className="font-medium">{t('partPay.byItems')}</legend>
          {items.map(({ key, item }) => (
            <label key={key} className="flex items-center gap-2 text-sm">
              <input type="checkbox" checked={picked.has(key)} onChange={() => pick(key)} />
              <span className="flex-1">{item.qty} × {l(item.name)}</span>
              <span className="tabular-nums">{money(item.lineTotal)}</span>
            </label>
          ))}
        </fieldset>
      )}
      <label className="font-medium">{t('partPay.amount')}
        <input value={amount} onChange={(e) => { setPicked(new Set()); setAmount(decimalInput(e.target.value)) }} inputMode="decimal" placeholder={due} className="field mt-1 tabular-nums" />
      </label>
      {method === 'CASH' && (
        <label className="font-medium">{t('partPay.received')}
          <input value={received} onChange={(e) => setReceived(decimalInput(e.target.value))} inputMode="decimal" className="field mt-1 tabular-nums" />
        </label>
      )}
      {localChange > 0 && <p className="text-lg font-semibold tabular-nums">{t('partPay.change')}: {money(localChange.toFixed(2))}</p>}
      {pay.error && <p role="alert" className="rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(pay.error, t)}</p>}
      {change && <p role="status" className="rounded-xl bg-st-ready p-3 font-semibold text-st-ready-ink">{t('partPay.giveChange', { change: money(change) })}</p>}
      <button type="submit" disabled={pay.isPending || localChange < 0 || (method === 'CASH' && !cashAccepted)} className="btn btn-primary min-h-12">
        {t('partPay.accept', { amount: money(sum.toFixed(2)) })}
      </button>
    </form>
  )
}
