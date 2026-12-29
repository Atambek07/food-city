import { useEffect, useRef, useState } from 'react'
import type { TFunction } from 'i18next'
import { Link } from 'react-router'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas, type Schemas } from '../../api/client'
import { useClaims } from '../../auth/RequireRole'
import { bishkekParts, hhmm } from '../../components/bishkekTime'
import { Icon } from '../../components/Icon'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { useMoney } from '../../components/useMoney'
import { useStomp } from '../../ws/useStomp'
import { FloorCanvas } from '../admin/layout/FloorCanvas'
import { StaffShell } from '../staff/StaffShell'
import { beep, useSound } from '../staff/sound'
import { SoundUnlock } from '../staff/SoundUnlock'
import { problemText } from '../../api/problem'

type Floor = OrderSchemas['FloorView']
type FloorTable = OrderSchemas['FloorTable']
type Alert = OrderSchemas['FloorAlert']
type Request = OrderSchemas['StaffRequestView']
type Table = Schemas['Table']
type Reservation = Schemas['Reservation']
type VisitStatus = FloorTable['visit']['status']
type Draft = { text: string; visitId?: number }
type Waiter = Floor['waiters'][number]

/** «Айгуль · на перерыве, подменяет Бек»: админ сразу видит, к кому идти по столу. */
function waiterLabel(t: TFunction, name: string | null | undefined, w?: Waiter): string {
  if (!name) return t('floor.noWaiter')
  if (w?.status !== 'ON_BREAK') return name
  return `${name} · ${w.coverName ? t('floor.coveredBy', { name: w.coverName }) : t('floor.onBreak')}`
}

type Tone = VisitStatus | 'FREE' | 'ALERT'
// Цвет — подсказка, статус всегда есть текстом и на самой плитке. Фоны — статусы бренда (st-*); проблема — тёмная, её видно первой.
const COLORS: Record<Tone, string> = {
  FREE: '#ffffff', OPEN: '#ede4e0', SERVING: '#d8f0e0', BILL_REQUESTED: '#fcebc7', PAID: '#fcddc8',
  CLEANING: '#d6d3d1', CLOSED: '#ffffff', ALERT: '#8e1f17',
}
const alertKey = (a: Alert) => `${a.type}-${a.refId ?? a.visitId ?? a.tableNumber}`
const SOON_MINUTES = 120

/**
 * Операционный центр «Зал» /floor (R6, ТЗ v1.0 §6.7, С9): план этажа с живыми статусами, предупреждения, панель стола
 * с переназначением, брони на ближайшие 2 часа, запросы и поручения. Обновление — раз в 15 с и сразу по /topic/admin.
 */
export function FloorPage() {
  const { t } = useTranslation()
  const l = useLocalized()
  const { sub, role, hallId: ownHall } = useClaims()
  // админ этажа видит только свой зал: без выбора этажа и без ссылки в админку
  const floorAdmin = role === 'FLOOR_ADMIN'
  const queryClient = useQueryClient()
  const halls = useQuery({ queryKey: ['admin', 'halls'], queryFn: () => api<Schemas['Hall'][]>('core', '/api/admin/halls') })
  const [picked, setPicked] = useState<number>()
  const hallId = floorAdmin ? ownHall : picked ?? halls.data?.[0]?.id
  const [selected, setSelected] = useState<string>()
  const [draft, setDraft] = useState<Draft>()
  const [sound, setSound, soundLocked, unlockSound] = useSound('fc-floor-sound')

  const floor = useQuery({
    queryKey: ['floor', hallId], enabled: !!hallId, refetchInterval: 15_000,
    queryFn: () => api<Floor>('order', `/api/admin/floor?hallId=${hallId}`),
  })
  const tables = useQuery({
    queryKey: ['admin', 'tables', hallId], enabled: !!hallId,
    queryFn: () => api<Table[]>('core', `/api/admin/tables?hallId=${hallId}`),
  })
  const today = bishkekParts().date
  const bookings = useQuery({
    queryKey: ['floor', 'bookings', today], refetchInterval: 60_000,
    queryFn: () => api<Reservation[]>('core', `/api/cashier/reservations?date=${today}`),
  })
  const refresh = () => void queryClient.invalidateQueries({ queryKey: ['floor'] })
  useStomp('/topic/admin', refresh)
  useStomp(sub ? `/topic/staff/${sub}` : null, refresh)

  const waiterById = new Map((floor.data?.waiters ?? []).map((w) => [w.userId, w]))
  const visitByTable = new Map((floor.data?.tables ?? []).map((x) => [x.visit.tableNumber, x]))
  const alertTables = new Set((floor.data?.alerts ?? []).map((a) => a.tableNumber).filter(Boolean))
  const placed = (tables.data ?? []).filter((x) => x.active)
  const toneOf = (number: string): Tone => alertTables.has(number) ? 'ALERT' : visitByTable.get(number)?.visit.status ?? 'FREE'
  const hallName = l(halls.data?.find((h) => h.id === hallId)?.name)

  // новый вызов или проблема — звук, как у кухни; первая загрузка и смена этажа не звучат
  const seen = useRef<{ hall?: number; keys: Set<string> }>({ keys: new Set() })
  useEffect(() => {
    const alerts = floor.data?.alerts
    if (!alerts) return
    const keys = alerts.map(alertKey)
    if (sound && seen.current.hall === hallId && keys.some((k) => !seen.current.keys.has(k))) beep()
    seen.current = { hall: hallId, keys: new Set(keys) }
  }, [floor.data, hallId, sound])

  const actions = (
    <>
      {!floorAdmin && (
        <label className="flex items-center gap-2 font-medium">{t('floor.hall')}
          <select value={hallId ?? ''} onChange={(e) => { setPicked(Number(e.target.value)); setSelected(undefined) }} className="field w-auto">
            {(halls.data ?? []).map((h) => <option key={h.id} value={h.id}>{l(h.name)}</option>)}
          </select>
        </label>
      )}
      <button type="button" aria-pressed={sound} onClick={() => setSound(!sound)} className={`btn ${sound ? 'bg-cream text-brand' : 'border border-cream/60'}`}>
        <Icon name={sound ? 'bell' : 'bellOff'} /> <span className="ml-2">{t('staff.sound')}</span>
      </button>
      {!floorAdmin && <Link to="/admin" className="btn border border-cream/60">{t('admin.title')}</Link>}
    </>
  )

  return (
    // админ этажа видит название своего этажа в заголовке, остальные выбирают этаж в шапке
    <StaffShell title={floorAdmin && hallName ? `${t('floor.title')} · ${hallName}` : t('floor.title')} actions={actions}>
      <SoundUnlock locked={soundLocked} onUnlock={unlockSound} />
      {/* на планшете предупреждения идут первыми: вызов гостя не должен оказаться ниже плана */}
      <main className="grid gap-4 p-4 xl:grid-cols-[1fr_26rem] xl:grid-rows-[auto_1fr]">
        <div className="xl:col-start-2 xl:row-start-1">
          <Alerts alerts={floor.data?.alerts ?? []} onShow={setSelected} />
        </div>
        <section className="grid content-start gap-3 xl:col-start-1 xl:row-span-2 xl:row-start-1">
          <QueryState isLoading={halls.isLoading || floor.isLoading} error={halls.error ?? floor.error} onRetry={() => void floor.refetch()} />
          {placed.length > 0 && (
            <FloorCanvas tables={placed} readOnly={false} fit selected={placed.findIndex((x) => x.number === selected)}
              color={(x) => COLORS[toneOf(x.number)]} label={(x) => <TileLabel number={x.number} tone={toneOf(x.number)} />}
              onSelect={(i) => setSelected(placed[i].number)} />
          )}
          {placed.some((x) => x.demo) && <p className="text-sm text-muted">{t('floor.demoLayout')}</p>}
          <ul aria-label={t('floor.legend')} className="flex flex-wrap gap-3 text-sm">
            {(['FREE', 'OPEN', 'SERVING', 'BILL_REQUESTED', 'PAID', 'CLEANING', 'ALERT'] as const).map((k) => (
              <li key={k} className="flex items-center gap-1"><span aria-hidden className="inline-block size-4 rounded border border-ink/30" style={{ backgroundColor: COLORS[k] }} />{t(`floor.status.${k}`)}</li>
            ))}
          </ul>
          <TableList tables={floor.data?.tables ?? []} waiters={waiterById} alerts={alertTables} selected={selected} onSelect={setSelected} />
        </section>
        <aside className="grid content-start gap-4 xl:col-start-2 xl:row-start-2">
          {selected && (
            <TablePanel number={selected} entry={visitByTable.get(selected)} waiters={floor.data?.waiters ?? []} waiterById={waiterById}
              onTask={(visitId) => setDraft({ text: '', visitId })} />
          )}
          <Bookings list={(bookings.data ?? []).filter((r) => r.hallId === hallId)} tables={tables.data ?? []}
            busy={(number) => visitByTable.has(number)} onPrepare={(text) => setDraft({ text })} />
          <Tasks key={JSON.stringify(draft ?? null)} draft={draft} hallId={hallId} requests={floor.data?.requests ?? []}
            waiters={floor.data?.waiters ?? []} staff={floor.data?.staff ?? []} />
        </aside>
      </main>
    </StaffShell>
  )
}

/** Номер и короткий статус на плитке плана: цвет только помогает, читается текст. */
function TileLabel({ number, tone }: { number: string; tone: Tone }) {
  const { t } = useTranslation()
  return (
    <span className={`grid ${tone === 'ALERT' ? 'text-white' : 'text-ink'}`}>
      <span>{number}{tone === 'ALERT' && ' !'}</span>
      {tone !== 'FREE' && tone !== 'CLOSED' && <span className="text-xs font-medium">{t(`floor.short.${tone}`)}</span>}
    </span>
  )
}

function TableList({ tables, waiters, alerts, selected, onSelect }: { tables: FloorTable[]; waiters: Map<number, Waiter>; alerts: Set<string | null | undefined>; selected?: string; onSelect: (n: string) => void }) {
  const { t } = useTranslation()
  const money = useMoney()
  if (tables.length === 0) return <p className="text-muted">{t('floor.noTables')}</p>
  return (
    <ul aria-label={t('floor.activeTables')} className="grid gap-2 sm:grid-cols-2">
      {tables.map(({ visit: v, waiterName }) => (
        <li key={v.id}>
          <button type="button" aria-pressed={selected === v.tableNumber} onClick={() => onSelect(v.tableNumber)}
            className={`w-full rounded-xl bg-white p-3 text-left aria-pressed:ring-4 aria-pressed:ring-brand ${alerts.has(v.tableNumber) ? 'border-2 border-st-cancel' : ''}`}>
            <span className="font-semibold">{t('staff.table', { n: v.tableNumber })}</span> · {t(`floor.status.${v.status}`)}
            <span className="block text-sm text-muted">{waiterLabel(t, waiterName, v.waiterId == null ? undefined : waiters.get(v.waiterId))} · {t('floor.guests', { n: v.guests ?? 0 })} · {money(v.amountDue)}</span>
          </button>
        </li>
      ))}
    </ul>
  )
}

function Alerts({ alerts, onShow }: { alerts: Alert[]; onShow: (table: string) => void }) {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const resolve = useMutation({
    mutationFn: ({ id, action }: { id: number; action: 'done' | 'cancel' }) => api<Request>('order', `/api/admin/requests/${id}/${action}`, { method: 'POST' }),
    onSettled: () => queryClient.invalidateQueries({ queryKey: ['floor'] }),
  })
  return (
    <section aria-labelledby="floor-alerts" className="rounded-2xl bg-white p-4">
      <h2 id="floor-alerts" className="mb-2 font-semibold">{t('floor.alerts')}{alerts.length > 0 && ` · ${alerts.length}`}</h2>
      {resolve.error && <p role="alert" className="mb-2 rounded-xl bg-st-cancel p-2 text-st-cancel-ink">{problemText(resolve.error, t)}</p>}
      {alerts.length === 0 ? <p className="text-muted">{t('floor.noAlerts')}</p> : (
        <ul className="grid gap-2">
          {alerts.map((a, i) => (
            <li key={`${alertKey(a)}-${i}`} className={`rounded-xl p-3 ${a.severity === 'CRITICAL' ? 'bg-st-cancel text-st-cancel-ink' : 'bg-st-cooking text-st-cooking-ink'}`}>
              {a.severity === 'CRITICAL' && <><strong>{t('floor.critical')}:</strong>{' '}</>}
              {t(`floor.alert.${a.type}`, { table: a.tableNumber ?? '—', n: a.minutes, wait: a.minutes < 1 ? t('floor.justNow') : t('staff.minutes', { n: a.minutes }), who: a.who ?? '—', text: a.text ?? '' })}
              <div className="mt-2 flex flex-wrap gap-2">
                {a.tableNumber && <button type="button" onClick={() => onShow(a.tableNumber!)} className="btn min-h-10 bg-white text-ink">{t('floor.show')}</button>}
                {(a.type === 'STAFF_CALL' || a.type.startsWith('GUEST_')) && a.refId != null && (
                  <button type="button" disabled={resolve.isPending} onClick={() => resolve.mutate({ id: a.refId!, action: 'done' })} className="btn btn-ok min-h-10">{t('floor.resolved')}</button>
                )}
                {a.type === 'TASK_OVERDUE' && a.refId != null && (
                  <button type="button" disabled={resolve.isPending} onClick={() => resolve.mutate({ id: a.refId!, action: 'cancel' })} className="btn min-h-10 bg-white text-ink">{t('floor.cancelTask')}</button>
                )}
              </div>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

function TablePanel({ number, entry, waiters, waiterById, onTask }: { number: string; entry?: FloorTable; waiters: Floor['waiters']; waiterById: Map<number, Waiter>; onTask: (visitId: number) => void }) {
  const { t } = useTranslation()
  const money = useMoney()
  const queryClient = useQueryClient()
  const [to, setTo] = useState('')
  const reassign = useMutation({
    mutationFn: () => api<FloorTable>('order', `/api/admin/visits/${entry!.visit.id}/waiter`, { method: 'POST', body: JSON.stringify({ waiterId: Number(to) }) }),
    onSuccess: () => { setTo(''); return queryClient.invalidateQueries({ queryKey: ['floor'] }) },
  })
  const v = entry?.visit
  return (
    <section aria-labelledby="floor-table" className="grid gap-2 rounded-2xl bg-white p-4">
      <h2 id="floor-table" className="font-semibold">{t('staff.table', { n: number })}</h2>
      {!v ? <p className="text-muted">{t('floor.status.FREE')}</p> : (
        <>
          <dl className="grid grid-cols-2 gap-1 text-sm">
            <dt className="text-muted">{t('floor.statusLabel')}</dt><dd>{t(`floor.status.${v.status}`)}</dd>
            <dt className="text-muted">{t('floor.waiter')}</dt><dd>{waiterLabel(t, entry.waiterName, v.waiterId == null ? undefined : waiterById.get(v.waiterId))}</dd>
            <dt className="text-muted">{t('floor.guestsLabel')}</dt><dd>{v.guests ?? '—'}</dd>
            <dt className="text-muted">{t('floor.opened')}</dt><dd>{hhmm(bishkekParts(Date.parse(v.openedAt)).minutes)}</dd>
            <dt className="text-muted">{t('floor.orders')}</dt><dd>{v.ordersCount}</dd>
            <dt className="text-muted">{t('floor.due')}</dt><dd>{money(v.amountDue)}</dd>
          </dl>
          <form className="grid gap-2" onSubmit={(e) => { e.preventDefault(); reassign.mutate() }}>
            <label className="font-medium">{t('floor.reassignTo')}
              <select required value={to} onChange={(e) => setTo(e.target.value)} className="field mt-1">
                <option value="">{t('floor.chooseStaff')}</option>
                {waiters.filter((w) => w.userId !== v.waiterId).map((w) => (
                  <option key={w.userId} value={w.userId}>{w.name} · {t('floor.tablesCount', { n: w.tables })}{w.status === 'ON_BREAK' ? ` · ${t('floor.onBreak')}` : ''}</option>
                ))}
              </select>
            </label>
            {reassign.error && <p role="alert" className="rounded-xl bg-st-cancel p-2 text-st-cancel-ink">{problemText(reassign.error, t)}</p>}
            <div className="flex flex-wrap gap-2">
              <button type="submit" disabled={reassign.isPending} className="btn btn-primary min-h-11">{t('floor.reassign')}</button>
              <button type="button" onClick={() => onTask(v.id)} className="btn btn-secondary min-h-11">{t('floor.taskForTable')}</button>
            </div>
          </form>
        </>
      )}
    </section>
  )
}

function Bookings({ list, tables, busy, onPrepare }: { list: Reservation[]; tables: Table[]; busy: (number: string) => boolean; onPrepare: (text: string) => void }) {
  const { t } = useTranslation()
  const now = Date.now()
  const soon = list
    .filter((r) => (r.status === 'CONFIRMED' || r.status === 'PENDING') && Date.parse(r.startsAt) - now <= SOON_MINUTES * 60_000 && Date.parse(r.startsAt) > now - 30 * 60_000)
    .sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt))
  const numberOf = (id?: number | null) => tables.find((x) => x.id === id)?.number
  return (
    <section aria-labelledby="floor-bookings" className="rounded-2xl bg-white p-4">
      <h2 id="floor-bookings" className="mb-2 font-semibold">{t('floor.bookings')}</h2>
      {soon.length === 0 ? <p className="text-muted">{t('floor.noBookings')}</p> : (
        <ul className="grid gap-2">
          {soon.map((r) => {
            const inMin = Math.round((Date.parse(r.startsAt) - now) / 60_000)
            const time = hhmm(bishkekParts(Date.parse(r.startsAt)).minutes)
            const table = numberOf(r.tableId)
            // стол брони ещё занят гостями, а до прихода ≤ 30 мин — его надо освободить и подготовить
            const notReady = !!table && busy(table) && inMin <= 30
            return (
              <li key={r.id} className={`rounded-xl border p-3 ${notReady ? 'border-st-cancel' : ''}`}>
                <span className="font-semibold">{time}</span> · {r.name} · {t('floor.guests', { n: r.guests })}{table && ` · ${t('staff.table', { n: table })}`}
                <span className="block text-sm">{inMin <= 0 ? t('floor.arrivingNow') : t('floor.inMinutes', { n: inMin })}{inMin <= 15 && inMin > 0 && ` · ${t('floor.guestSoon')}`}</span>
                {notReady && <span className="block text-sm font-semibold text-st-cancel-ink">{t('floor.tableNotReady')}</span>}
                {table && (
                  <button type="button" onClick={() => onPrepare(t('floor.prepareText', { table, time }))} className="btn btn-secondary mt-2 min-h-10">{t('floor.prepare')}</button>
                )}
              </li>
            )
          })}
        </ul>
      )}
    </section>
  )
}

/** Поручения и прочие запросы зала. Черновик из панели стола или брони задаёт начальные значения (форма пересоздаётся по key). */
function Tasks({ requests, waiters, staff, hallId, draft }: { requests: Request[]; waiters: Floor['waiters']; staff: Floor['staff']; hallId?: number; draft?: Draft }) {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const [form, setForm] = useState({ to: '', text: draft?.text ?? '', due: '15', visitId: draft?.visitId })
  // форма свёрнута, пока поручение не нужно: черновик из панели стола или брони открывает её сразу
  const [open, setOpen] = useState(!!draft)
  const create = useMutation({
    mutationFn: () => api<Request>('order', '/api/admin/tasks', {
      method: 'POST', body: JSON.stringify({ toUserId: Number(form.to), text: form.text, dueMinutes: Number(form.due), visitId: form.visitId ?? null, hallId: hallId ?? null }),
    }),
    onSuccess: () => { setForm({ to: '', text: '', due: '15', visitId: undefined }); setOpen(false); return queryClient.invalidateQueries({ queryKey: ['floor'] }) },
  })
  const cancel = useMutation({
    mutationFn: (r: Request) => api<Request>('order', `/api/admin/requests/${r.id}/${r.type === 'TASK' ? 'cancel' : 'done'}`, { method: 'POST' }),
    onSettled: () => queryClient.invalidateQueries({ queryKey: ['floor'] }),
  })
  const live = (r: Request) => r.status === 'OPEN' || (r.type === 'TASK' && r.status === 'ACCEPTED')
  // вызовы гостей и администратора уже в предупреждениях (там же «Решено»), передачи стола решают официанты
  const shown = requests.filter((r) => r.type === 'TASK' || (live(r) && !r.type.startsWith('GUEST_') && r.type !== 'HANDOVER' && r.type !== 'CALL_ADMIN' && r.type !== 'URGENT'))
  return (
    <section aria-labelledby="floor-tasks" className="grid gap-3 rounded-2xl bg-white p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 id="floor-tasks" className="font-semibold">{t('floor.tasks')}</h2>
        {!open && <button type="button" onClick={() => setOpen(true)} className="btn btn-secondary min-h-10 whitespace-nowrap">{t('floor.newTask')}</button>}
      </div>
      {open && <form className="grid gap-2" onSubmit={(e) => { e.preventDefault(); create.mutate() }}>
        <label className="font-medium">{t('floor.taskTo')}
          <select required value={form.to} onChange={(e) => setForm({ ...form, to: e.target.value })} className="field mt-1">
            <option value="">{t('floor.chooseStaff')}</option>
            <optgroup label={t('floor.groupWaiters')}>
              {waiters.map((w) => <option key={w.userId} value={w.userId}>{w.name}{w.status === 'ON_BREAK' ? ` · ${t('floor.onBreak')}` : ''}</option>)}
            </optgroup>
            {staff.length > 0 && (
              <optgroup label={t('floor.groupStaff')}>
                {staff.map((s) => <option key={s.userId} value={s.userId}>{s.name} · {t(`role.${s.role}`)}{s.status === 'ON_BREAK' ? ` · ${t('floor.onBreak')}` : ''}</option>)}
              </optgroup>
            )}
          </select>
        </label>
        <label className="font-medium">{t('floor.taskText')}
          <input required maxLength={500} value={form.text} onChange={(e) => setForm({ ...form, text: e.target.value })} className="field mt-1" />
        </label>
        <label className="font-medium">{t('floor.taskDue')}
          <input type="number" min={1} max={720} required value={form.due} onChange={(e) => setForm({ ...form, due: e.target.value })} className="field mt-1 w-28" />
        </label>
        {create.error && <p role="alert" className="rounded-xl bg-st-cancel p-2 text-st-cancel-ink">{problemText(create.error, t)}</p>}
        <div className="flex gap-2">
          <button type="submit" disabled={create.isPending} className="btn btn-primary min-h-11 flex-1">{t('floor.assign')}</button>
          <button type="button" onClick={() => { setOpen(false); create.reset() }} className="btn btn-secondary min-h-11">{t('guestVisit.cancel')}</button>
        </div>
      </form>}
      {!open && shown.length === 0 && <p className="text-muted">{t('floor.noTasks')}</p>}
      {cancel.error && <p role="alert" className="rounded-xl bg-st-cancel p-2 text-st-cancel-ink">{problemText(cancel.error, t)}</p>}
      {shown.length > 0 && (
        <ul className="grid gap-2 text-sm">
          {shown.map((r) => (
            <li key={r.id} className="rounded-xl border p-2">
              <span className="font-semibold">{t(`requests.type.${r.type}`)}</span>{r.tableNumber && ` · ${r.tableNumber}`} · {r.type === 'TASK' ? r.toName : r.fromName} — {t(`floor.taskStatus.${r.status}`)}
              {r.text && <span className="block">«{r.text}»</span>}
              {r.dueAt && live(r) && <span className="block text-muted">{t('floor.dueAt', { time: hhmm(bishkekParts(Date.parse(r.dueAt)).minutes) })}</span>}
              {live(r) && (
                <button type="button" disabled={cancel.isPending} onClick={() => cancel.mutate(r)} className="btn btn-secondary mt-1 min-h-10">{t(r.type === 'TASK' ? 'floor.cancelTask' : 'floor.resolved')}</button>
              )}
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
