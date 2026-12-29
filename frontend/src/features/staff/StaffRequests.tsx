import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'
import { useClaims } from '../../auth/RequireRole'
import { bishkekParts, hhmm } from '../../components/bishkekTime'
import { Dialog } from '../../components/Dialog'
import { QueryState } from '../../components/QueryState'
import { useStomp } from '../../ws/useStomp'
import { ShiftBar } from './ShiftBar'
import { problemText } from '../../api/problem'

type Request = OrderSchemas['StaffRequestView']
type Colleague = { userId: number; name: string; status: string }
const TYPES = ['HELP', 'CALL_ADMIN', 'EXTRA_STAFF', 'ORDER_PROBLEM', 'URGENT'] as const

/** Запросы сотрудника (R5a): список и обновление по WS — свой топик и топик зала (там только id, текст — по API). */
export function useStaffRequests() {
  const { sub, hallId } = useClaims()
  const queryClient = useQueryClient()
  const query = useQuery({ queryKey: ['staffRequests'], queryFn: () => api<Request[]>('order', '/api/staff/requests'), refetchInterval: 30_000 })
  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['staffRequests'] })
    void queryClient.invalidateQueries({ queryKey: ['visits'] })
  }
  useStomp<{ kind?: string }>(sub ? `/topic/staff/${sub}` : null, event => {
    if (event.kind === 'cover') void queryClient.invalidateQueries({ queryKey: ['visits'] })
    else if (!event.kind || event.kind === 'request') refresh()
  })
  useStomp(hallId ? `/topic/staff-hall/${hallId}` : null, refresh)
  const incoming = (query.data ?? []).filter((r) => r.forMe && r.status === 'OPEN').length
  return { query, incoming }
}

export function useColleagues(enabled: boolean) {
  return useQuery({ queryKey: ['colleagues'], queryFn: () => api<Colleague[]>('order', '/api/staff/colleagues'), enabled })
}

/**
 * Запросы (R5a, ТЗ v1.0 §6.5): входящие с действиями, свои открытые (можно отозвать), новый запрос — всем в зале
 * или коллеге. Передачу стола начинают из карточки стола, здесь её принимают или отклоняют.
 */
export function StaffRequests({ query, compose = true }: { query: ReturnType<typeof useStaffRequests>['query']; compose?: boolean }) {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const act = useMutation({
    mutationFn: ({ id, action }: { id: number; action: 'accept' | 'decline' | 'done' }) =>
      api<Request>('order', `/api/staff/requests/${id}/${action}`, { method: 'POST' }),
    onSettled: () => {
      void queryClient.invalidateQueries({ queryKey: ['staffRequests'] })
      void queryClient.invalidateQueries({ queryKey: ['visits'] })
    },
  })
  const list = query.data ?? []
  // поручение (R6) после «Принять» остаётся в работе до «Выполнено»
  const live = (r: Request) => r.status === 'OPEN' || (r.type === 'TASK' && r.status === 'ACCEPTED')
  const open = list.filter(live)
  const closed = list.filter((r) => !live(r)).slice(0, 10)
  return (
    <div className="grid gap-4">
      {compose && <NewRequest />}
      {act.error && <p role="alert" className="rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(act.error, t)}</p>}
      <QueryState isLoading={query.isLoading} error={query.error} onRetry={() => void query.refetch()} />
      {query.data && open.length === 0 && <p className="text-muted">{t('requests.empty')}</p>}
      <ul className="grid gap-3">
        {open.map((r) => (
          <li key={r.id} className={`rounded-2xl bg-white p-4 ${r.forMe ? 'border-2 border-brand' : ''}`}>
            <p className="font-semibold">{t(`requests.type.${r.type}`)}{r.tableNumber && ` · ${t('staff.table', { n: r.tableNumber })}`}</p>
            <p className="text-sm text-muted">{r.mine ? t('requests.toWho', { name: r.toName ?? t('requests.everyone') }) : t('requests.fromWho', { name: r.fromName })}</p>
            {r.text && <p className="mt-1">«{r.text}»</p>}
            {r.dueAt && <p className="text-sm text-muted">{t('requests.due', { time: hhmm(bishkekParts(Date.parse(r.dueAt)).minutes) })}{r.status === 'ACCEPTED' && ` · ${t('requests.inWork')}`}</p>}
            <div className="mt-3 flex flex-wrap gap-2">
              {r.forMe && r.type === 'TASK' && r.status === 'OPEN' && (
                <>
                  <button type="button" disabled={act.isPending} onClick={() => act.mutate({ id: r.id, action: 'accept' })} className="btn btn-primary min-h-12 flex-1">{t('requests.acceptTask')}</button>
                  <button type="button" disabled={act.isPending} onClick={() => act.mutate({ id: r.id, action: 'decline' })} className="btn btn-secondary min-h-12">{t('requests.decline')}</button>
                </>
              )}
              {r.forMe && r.type === 'TASK' && r.status === 'ACCEPTED' && (
                <button type="button" disabled={act.isPending} onClick={() => act.mutate({ id: r.id, action: 'done' })} className="btn btn-ok min-h-12 flex-1">{t('requests.done')}</button>
              )}
              {r.forMe && r.type === 'HANDOVER' && (
                <>
                  <button type="button" disabled={act.isPending} onClick={() => act.mutate({ id: r.id, action: 'accept' })} className="btn btn-primary min-h-12 flex-1">{t('requests.accept')}</button>
                  <button type="button" disabled={act.isPending} onClick={() => act.mutate({ id: r.id, action: 'decline' })} className="btn btn-secondary min-h-12">{t('requests.decline')}</button>
                </>
              )}
              {r.type !== 'HANDOVER' && r.type !== 'TASK' && (r.forMe || r.mine) && (
                <button type="button" disabled={act.isPending} onClick={() => act.mutate({ id: r.id, action: 'done' })} className="btn btn-ok min-h-12 flex-1">{t('requests.done')}</button>
              )}
              {r.mine && r.type === 'HANDOVER' && (
                <button type="button" disabled={act.isPending} onClick={() => act.mutate({ id: r.id, action: 'decline' })} className="btn btn-secondary min-h-12">{t('requests.withdraw')}</button>
              )}
            </div>
          </li>
        ))}
      </ul>
      {closed.length > 0 && (
        <section>
          <h2 className="mb-2 font-semibold">{t('requests.history')}</h2>
          <ul className="grid gap-1 text-sm text-muted">
            {closed.map((r) => (
              <li key={r.id}>{t(`requests.type.${r.type}`)}{r.tableNumber && ` · ${r.tableNumber}`} — {t(`requests.status.${r.status}`)}</li>
            ))}
          </ul>
        </section>
      )}
    </div>
  )
}

/**
 * Поручения кассиру и повару от администратора (R6): кнопка в шапке со счётчиком новых, список — в окне.
 * Писать запросы залу им не нужно: зала у их смены нет.
 */
export function StaffTasksButton() {
  const { t } = useTranslation()
  const [open, setOpen] = useState(false)
  const { query, incoming } = useStaffRequests()
  const queryClient = useQueryClient()
  // поручение дают только сотруднику на смене: без смены его нет в списке «Кому» у администратора.
  // Смена — своя кнопка в шапке: подсветка «Поручений» значит только «есть новое», иначе её перестанут замечать.
  const shift = useQuery({ queryKey: ['shift', 'me'], queryFn: () => api<OrderSchemas['MyShifts']>('order', '/api/staff/shifts/me'), refetchInterval: 60_000 })
  const offShift = shift.isSuccess && !shift.data.current
  const start = useMutation({
    mutationFn: () => api('order', '/api/staff/shifts/start', { method: 'POST' }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['shift'] }),
  })
  return (
    <>
      {offShift && (
        <button type="button" disabled={start.isPending} onClick={() => start.mutate()}
          className="btn min-h-12 border border-cream/60">
          {t('shift.start')}
        </button>
      )}
      {start.error && <span role="alert" className="text-sm">{problemText(start.error, t)}</span>}
      <button type="button" onClick={() => setOpen(true)}
        className={`btn min-h-12 ${incoming > 0 ? 'bg-cream text-brand' : 'border border-cream/60'}`}>
        {t('requests.myTasks')}{incoming > 0 && ` · ${incoming}`}
      </button>
      {open && (
        <Dialog title={t('requests.myTasks')} onClose={() => setOpen(false)}>
          <div className="-mx-4 mb-3"><ShiftBar /></div>
          <StaffRequests query={query} compose={false} />
          <button type="button" className="btn btn-secondary mt-3 min-h-12" onClick={() => setOpen(false)}>{t('cashier.close')}</button>
        </Dialog>
      )}
    </>
  )
}

function NewRequest() {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const [open, setOpen] = useState(false)
  const [type, setType] = useState<(typeof TYPES)[number]>('HELP')
  const [to, setTo] = useState('')
  const [text, setText] = useState('')
  const colleagues = useColleagues(open)
  const send = useMutation({
    mutationFn: () => api<Request>('order', '/api/staff/requests', {
      method: 'POST', body: JSON.stringify({ type, toUserId: to ? Number(to) : null, text: text || null }),
    }),
    onSuccess: () => {
      setOpen(false)
      setText('')
      setTo('')
      return queryClient.invalidateQueries({ queryKey: ['staffRequests'] })
    },
  })
  if (!open) return <button type="button" onClick={() => setOpen(true)} className="btn btn-primary min-h-12">{t('requests.new')}</button>
  return (
    <form className="grid gap-3 rounded-2xl bg-white p-4" onSubmit={(e) => { e.preventDefault(); send.mutate() }}>
      <label className="font-medium">{t('requests.typeLabel')}
        <select value={type} onChange={(e) => setType(e.target.value as (typeof TYPES)[number])} className="field mt-1">
          {TYPES.map((x) => <option key={x} value={x}>{t(`requests.type.${x}`)}</option>)}
        </select>
      </label>
      <label className="font-medium">{t('requests.toLabel')}
        <select value={to} onChange={(e) => setTo(e.target.value)} className="field mt-1">
          <option value="">{t('requests.everyone')}</option>
          {(colleagues.data ?? []).map((c) => <option key={c.userId} value={c.userId}>{c.name}</option>)}
        </select>
      </label>
      <label className="font-medium">{t('requests.textLabel')}
        <textarea value={text} onChange={(e) => setText(e.target.value)} maxLength={500} className="field mt-1" rows={2} />
      </label>
      {send.error && <p role="alert" className="rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(send.error, t)}</p>}
      <div className="flex gap-2">
        <button type="button" onClick={() => setOpen(false)} className="btn btn-secondary min-h-12">{t('staff.back')}</button>
        <button type="submit" disabled={send.isPending} className="btn btn-primary min-h-12 flex-1">{t('requests.send')}</button>
      </div>
    </form>
  )
}
