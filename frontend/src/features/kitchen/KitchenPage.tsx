import { useEffect, useState } from 'react'
import { Icon } from '../../components/Icon'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'
import { useClaims } from '../../auth/RequireRole'
import { Dialog, ReasonDialog } from '../../components/Dialog'
import { QueryState } from '../../components/QueryState'
import { useStomp } from '../../ws/useStomp'
import { ManagerTabs } from '../manage/ManageCooksPage'
import { StaffChatButton } from '../staff/StaffChat'
import { StaffTasksButton } from '../staff/StaffRequests'
import { StaffShell } from '../staff/StaffShell'
import { TicketItems } from '../staff/TicketItems'
import { minutesSince, STATIONS, upsertById } from '../staff/roles'
import { beep, useSound } from '../staff/sound'
import { SoundUnlock } from '../staff/SoundUnlock'
import { problemText } from '../../api/problem'

type Ticket = OrderSchemas['KitchenTicket']
type Action = { path: string; body?: unknown }

const COLUMNS = [
  { status: 'NEW', title: 'kitchen.colNew', empty: 'kitchen.emptyNew' },
  { status: 'COOKING', title: 'kitchen.colCooking', empty: 'kitchen.emptyCooking' },
  { status: 'READY', title: 'kitchen.colReady', empty: 'kitchen.emptyReady' },
] as const

function readStation(): string {
  try {
    return localStorage.getItem('fc-kitchen-station') ?? ''
  } catch {
    return '' // приватный режим — весь заказ
  }
}

const RESYNC_MS = 60_000 // страховка от потерянных событий WS
const REPEAT_MS = 30_000 // повтор сигнала, пока есть непринятые (дизайн S01)

/**
 * Кухня /kitchen (ТЗ С7, дизайн V2-Kitchen): планшет, тёмная тема. Колонки Новые → Готовятся → Готовы,
 * принять с ETA, готово (по цеху), выдано, отмена с причиной. Реальное время — /topic/kitchen/{venueId}.
 */
export function KitchenPage() {
  const { t } = useTranslation()
  const { venueId, role } = useClaims()
  const queryClient = useQueryClient()
  const [station, setStation] = useState(readStation)
  const [sound, setSound, soundLocked, unlockSound] = useSound('fc-kitchen-sound')
  const [accepting, setAccepting] = useState<Ticket | null>(null)
  const [cancelling, setCancelling] = useState<Ticket | null>(null)
  const [delaying, setDelaying] = useState<Ticket | null>(null)
  const [rollingBack, setRollingBack] = useState<Ticket | null>(null)
  const [showHanded, setShowHanded] = useState(false)
  const [now, setNow] = useState(Date.now())
  const queryKey = ['kitchen', station]

  const tickets = useQuery({
    queryKey,
    queryFn: () => api<Ticket[]>('order', `/api/kitchen/orders${station ? `?station=${station}` : ''}`),
    refetchInterval: RESYNC_MS,
  })
  // R3c: выданные сегодня — чтобы вернуть ошибочно выданный подзаказ; грузим, только когда список открыт
  const handed = useQuery({
    queryKey: ['kitchen', 'handed', station],
    queryFn: () => api<Ticket[]>('order', `/api/kitchen/orders?status=HANDED_OVER${station ? `&station=${station}` : ''}`),
    enabled: showHanded,
  })
  const action = useMutation({
    mutationFn: ({ path, body }: Action) => api<Ticket>('order', path, { method: 'POST', body: body ? JSON.stringify(body) : undefined }),
    onSuccess: () => {
      setAccepting(null)
      setCancelling(null)
      setDelaying(null)
      setRollingBack(null)
      return queryClient.invalidateQueries({ queryKey: ['kitchen'] })
    },
  })

  useStomp<Ticket>(venueId ? `/topic/kitchen/${venueId}` : null, (ticket) => {
    if (sound && ticket.status === 'NEW' && !tickets.data?.some((x) => x.id === ticket.id)) beep()
    // в топик приходит подзаказ целиком; планшету цеха нужны только его позиции — берём их у сервера
    if (station) void queryClient.invalidateQueries({ queryKey })
    else queryClient.setQueryData<Ticket[]>(queryKey, (list = []) => upsertById(list, ticket))
  }, { onConnect: () => void queryClient.invalidateQueries({ queryKey: ['kitchen'] }) })

  // ошибка прошлого действия не должна всплывать в новом окне
  const openAccept = (ticket: Ticket | null) => {
    action.reset()
    setAccepting(ticket)
  }
  const openCancel = (ticket: Ticket | null) => {
    action.reset()
    setCancelling(ticket)
  }
  const openDelay = (ticket: Ticket | null) => {
    action.reset()
    setDelaying(ticket)
  }
  const openRollback = (ticket: Ticket | null) => {
    action.reset()
    setRollingBack(ticket)
  }
  const dialogOpen = !!accepting || !!cancelling || !!delaying || !!rollingBack

  const hasNew = tickets.data?.some((x) => x.status === 'NEW') ?? false
  useEffect(() => {
    const timer = setInterval(() => {
      setNow(Date.now())
      if (sound && hasNew) beep()
    }, REPEAT_MS)
    return () => clearInterval(timer)
  }, [sound, hasNew])

  function chooseStation(value: string) {
    setStation(value)
    try {
      localStorage.setItem('fc-kitchen-station', value)
    } catch {
      // не запомнили цех — выбор живёт до перезагрузки
    }
  }

  const stationQuery = station ? `?station=${station}` : ''
  return (
    <StaffShell
      title={t('kitchen.title')}
      night
      actions={
        <>
          <ManagerTabs />
          <StaffChatButton />
          {role === 'COOK' && <StaffTasksButton />}
          {role === 'COOK' && <Link to="/stop-list" className="btn border border-cream/60">{t('manage.stopList')}</Link>}
          <label className="flex items-center gap-2">
            {t('kitchen.station')}
            <select value={station} onChange={(e) => chooseStation(e.target.value)} className="field w-auto py-1">
              <option value="">{t('station.ALL')}</option>
              {STATIONS.map((s) => <option key={s} value={s}>{t(`station.${s}`)}</option>)}
            </select>
          </label>
          <button type="button" aria-pressed={sound} onClick={() => setSound(!sound)} className={`btn ${sound ? 'bg-cream text-brand' : 'border border-cream/60'}`}>
            <Icon name={sound ? 'bell' : 'bellOff'} /> <span className="ml-2">{t('staff.sound')}</span>
          </button>
        </>
      }
    >
      <SoundUnlock locked={soundLocked} onUnlock={unlockSound} />
      {!venueId && <p role="alert" className="p-4">{t('kitchen.noVenue')}</p>}
      <QueryState isLoading={tickets.isLoading} error={tickets.error} onRetry={() => void tickets.refetch()} />
      {action.error && !dialogOpen && <p role="alert" className="mx-4 mt-3 rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(action.error, t)}</p>}
      {/* minmax(0,1fr): длинные русские кнопки не раздвигают колонку и карточка не наезжает на соседнюю */}
      <div className="grid gap-4 p-4 md:grid-cols-[repeat(3,minmax(0,1fr))]">
        {COLUMNS.map((column) => {
          const list = (tickets.data ?? []).filter((x) => x.status === column.status).sort(byPriority)
          return (
            <section key={column.status} aria-labelledby={`col-${column.status}`}>
              <h2 id={`col-${column.status}`} className="mb-3 text-xl font-semibold">
                {t(column.title)} <span className="opacity-70">· {list.length}</span>
              </h2>
              <ul className="grid gap-3">
                {list.map((ticket) => {
                  const cooked = minutesSince(ticket.acceptedAt, now)
                  const overdue = ticket.status === 'COOKING' && !!ticket.etaMinutes && cooked > ticket.etaMinutes
                  return (
                    <li key={ticket.id} className={`rounded-2xl border-2 bg-night-card p-4 ${overdue ? 'border-red-500' : ticket.status === 'NEW' ? 'border-cream' : 'border-transparent'}`}>
                      <div className="flex flex-wrap items-baseline gap-2">
                        <span className="text-2xl font-semibold tabular-nums">{ticket.orderNumber}</span>
                        {ticket.externalRef && <span className="font-bold break-all">{t(`orderSource.${ticket.source}`)} №{ticket.externalRef}</span>}
                        {ticket.rush && <span className="rounded-full bg-red-600 px-2 text-sm font-bold text-white">{t('kitchen.rush')}</span>}
                        <span className="rounded-full bg-st-new px-2 text-sm font-semibold text-st-new-ink">{t(`orderType.${ticket.orderType}`)}</span>
                        {ticket.tableNumber && <span className="font-semibold">{t('staff.table', { n: ticket.tableNumber })}</span>}
                        {ticket.paymentStatus !== 'PAID' && <span className="rounded-full bg-st-cooking px-2 text-sm font-semibold text-st-cooking-ink">{t('staff.unpaid')}</span>}
                      </div>
                      {ticket.status === 'COOKING' && (
                        <p className={`mt-1 tabular-nums ${overdue ? 'font-semibold text-red-300' : 'opacity-80'}`}>
                          {overdue && `${t('kitchen.overdue')} · `}{cooked} / {t('staff.minutes', { n: ticket.etaMinutes ?? 0 })}
                        </p>
                      )}
                      {ticket.status === 'COOKING' && ticket.etaReason && (
                        <p className="mt-1 text-sm opacity-80">{t('kitchen.delayedBecause', { reason: ticket.etaReason })}</p>
                      )}
                      {/* R3b: в работе каждую позицию можно отметить готовой отдельно */}
                      <TicketItems
                        items={ticket.items}
                        readyLabel={t('kitchen.itemReady')}
                        onReady={ticket.status === 'COOKING' && !action.isPending
                          ? (itemId) => action.mutate({ path: `/api/kitchen/orders/${ticket.id}/ready?item=${itemId}` })
                          : undefined}
                      />
                      {ticket.comment && <p className="mt-2 rounded-lg bg-black/30 p-2 italic">«{ticket.comment}»</p>}
                      <div className="mt-3 flex flex-wrap gap-2">
                        {ticket.status === 'NEW' && <button type="button" onClick={() => openAccept(ticket)} className="btn btn-primary min-h-12 flex-1">{t('kitchen.accept')}</button>}
                        {ticket.status === 'COOKING' && (
                          <button type="button" disabled={action.isPending} onClick={() => action.mutate({ path: `/api/kitchen/orders/${ticket.id}/ready${stationQuery}` })} className="btn btn-ok min-h-12 flex-1">
                            {t('kitchen.ready')}
                          </button>
                        )}
                        {ticket.status === 'COOKING' && (
                          <button type="button" onClick={() => openDelay(ticket)} className="btn min-h-12 border border-cream/40">{t('kitchen.delay')}</button>
                        )}
                        {ticket.status === 'READY' && (
                          <button type="button" disabled={action.isPending} onClick={() => action.mutate({ path: `/api/kitchen/orders/${ticket.id}/handed` })} className="btn btn-ok min-h-12 flex-1">
                            {t('kitchen.handed')}
                          </button>
                        )}
                        {ticket.status === 'READY' && (
                          <button type="button" onClick={() => openRollback(ticket)} className="btn min-h-12 border border-cream/40">{t('kitchen.backToCooking')}</button>
                        )}
                        <button type="button" onClick={() => openCancel(ticket)} className="btn min-h-12 border border-cream/40">{t('staff.cancel')}</button>
                      </div>
                    </li>
                  )
                })}
              </ul>
              {list.length === 0 && <p className="opacity-60">{t(column.empty)}</p>}
            </section>
          )
        })}
      </div>
      <section className="px-4 pb-6">
        <button type="button" aria-expanded={showHanded} onClick={() => setShowHanded(!showHanded)} className="btn border border-cream/40">{t('kitchen.handedToday')}</button>
        {showHanded && (
          <>
            <QueryState isLoading={handed.isLoading} error={handed.error} onRetry={() => void handed.refetch()} />
            <ul className="mt-3 grid gap-2 md:grid-cols-3">
              {(handed.data ?? []).slice().sort((a, b) => (b.handedAt ?? '').localeCompare(a.handedAt ?? '')).slice(0, 12).map((ticket) => (
                <li key={ticket.id} className="flex items-center gap-2 rounded-xl bg-night-card p-3">
                  <span className="flex-1 font-semibold tabular-nums">{ticket.orderNumber}{ticket.externalRef && ` · ${t(`orderSource.${ticket.source}`)} №${ticket.externalRef}`}{ticket.tableNumber && ` · ${t('staff.table', { n: ticket.tableNumber })}`}</span>
                  <button type="button" onClick={() => openRollback(ticket)} className="btn min-h-11 border border-cream/40">{t('kitchen.undoHanded')}</button>
                </li>
              ))}
            </ul>
            {handed.data?.length === 0 && <p className="mt-2 opacity-60">{t('staff.empty')}</p>}
          </>
        )}
      </section>
      {rollingBack && (
        <ReasonDialog
          title={t('kitchen.rollbackTitle', { number: rollingBack.orderNumber })}
          required
          busy={action.isPending}
          error={action.error}
          onSubmit={(reason) => action.mutate({ path: `/api/kitchen/orders/${rollingBack.id}/rollback`, body: { reason } })}
          onClose={() => openRollback(null)}
        />
      )}
      {accepting && (
        <AcceptDialog
          ticket={accepting}
          busy={action.isPending}
          error={action.error}
          onAccept={(etaMinutes) => action.mutate({ path: `/api/kitchen/orders/${accepting.id}/accept`, body: { etaMinutes } })}
          onClose={() => openAccept(null)}
        />
      )}
      {delaying && (
        <DelayDialog
          ticket={delaying}
          busy={action.isPending}
          error={action.error}
          onDelay={(addMinutes, reason) => action.mutate({ path: `/api/kitchen/orders/${delaying.id}/delay`, body: { addMinutes, reason } })}
          onClose={() => openDelay(null)}
        />
      )}
      {cancelling && (
        <ReasonDialog
          title={t('kitchen.cancelTitle', { number: cancelling.orderNumber })}
          required
          busy={action.isPending}
          error={action.error}
          onSubmit={(reason) => action.mutate({ path: `/api/kitchen/orders/${cancelling.id}/cancel`, body: { reason } })}
          onClose={() => openCancel(null)}
        />
      )}
    </StaffShell>
  )
}

/** Очередь кухни (ТЗ v1.0 §6.6): «Срочно» сверху, затем по курсу, затем по времени заказа. */
function byPriority(a: Ticket, b: Ticket) {
  return Number(!!b.rush) - Number(!!a.rush) || (a.course ?? 1) - (b.course ?? 1) || a.createdAt.localeCompare(b.createdAt)
}

const DELAY_REASONS = ['kitchen.reasonIngredient', 'kitchen.reasonLoad', 'kitchen.reasonRedo'] as const

/**
 * Задержка (R3, ТЗ v1.0 §6.6): +5/+10/+15 мин и причина — быстрые варианты или свой текст. Официант и журнал видят
 * причину, гость — только новое время.
 */
function DelayDialog({ ticket, busy, error, onDelay, onClose }: { ticket: Ticket; busy: boolean; error: Error | null; onDelay: (addMinutes: number, reason: string) => void; onClose: () => void }) {
  const { t } = useTranslation()
  const [add, setAdd] = useState(10)
  const [reason, setReason] = useState('')
  return (
    <Dialog title={t('kitchen.delayTitle', { number: ticket.orderNumber })} onClose={onClose} error={error}>
      <form className="grid gap-3" onSubmit={(e) => { e.preventDefault(); onDelay(add, reason.trim()) }}>
        <div role="group" aria-label={t('kitchen.delayBy')} className="grid grid-cols-3 gap-2">
          {[5, 10, 15].map((n) => (
            <button key={n} type="button" aria-pressed={add === n} onClick={() => setAdd(n)} className={`btn min-h-12 ${add === n ? 'btn-primary' : 'btn-secondary'}`}>+{t('staff.minutes', { n })}</button>
          ))}
        </div>
        <div role="group" aria-label={t('staff.reason')} className="flex flex-wrap gap-2">
          {DELAY_REASONS.map((key) => (
            <button key={key} type="button" aria-pressed={reason === t(key)} onClick={() => setReason(t(key))} className={`btn min-h-11 ${reason === t(key) ? 'btn-primary' : 'btn-secondary'}`}>{t(key)}</button>
          ))}
        </div>
        <label className="font-medium">{t('staff.reason')}
          <input value={reason} onChange={(e) => setReason(e.target.value)} required maxLength={200} className="field mt-1" />
        </label>
        <button type="submit" disabled={busy || !reason.trim()} className="btn btn-primary min-h-13">{t('kitchen.delaySubmit', { n: add })}</button>
      </form>
    </Dialog>
  )
}

const clampEta = (n: number) => Math.min(240, Math.max(1, n)) // AcceptRequest: 1…240

/** Принять с ETA (дизайн V2-KitchenAccept): по умолчанию подсказка сервера, 5/10/15 и −5/+5/+10. */
function AcceptDialog({ ticket, busy, error, onAccept, onClose }: { ticket: Ticket; busy: boolean; error: Error | null; onAccept: (eta: number) => void; onClose: () => void }) {
  const { t } = useTranslation()
  const [eta, setEta] = useState(clampEta(ticket.suggestedEtaMinutes || 10))
  return (
    <Dialog title={t('kitchen.acceptTitle', { number: ticket.orderNumber })} onClose={onClose} error={error}>
      <p className="font-medium">{t('kitchen.eta')}</p>
      <div role="group" aria-label={t('kitchen.eta')} className="mt-2 grid grid-cols-3 gap-2">
        {[5, 10, 15].map((n) => (
          <button key={n} type="button" aria-pressed={eta === n} onClick={() => setEta(n)} className={`btn min-h-12 ${eta === n ? 'btn-primary' : 'btn-secondary'}`}>
            {t('staff.minutes', { n })}
          </button>
        ))}
        {[-5, 5, 10].map((d) => (
          <button key={d} type="button" onClick={() => setEta(clampEta(eta + d))} className="btn btn-secondary min-h-12">
            {d > 0 ? `+${d}` : `−${-d}`}
          </button>
        ))}
      </div>
      <button type="button" disabled={busy} onClick={() => onAccept(eta)} className="btn btn-primary mt-4 min-h-13 w-full">
        {t('kitchen.acceptWith', { n: eta })}
      </button>
    </Dialog>
  )
}
