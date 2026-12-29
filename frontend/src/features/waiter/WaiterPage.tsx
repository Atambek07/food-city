import { useState } from 'react'
import { Icon } from '../../components/Icon'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'
import { useClaims } from '../../auth/RequireRole'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { useMoney } from '../../components/useMoney'
import { useStomp } from '../../ws/useStomp'
import { StaffChat } from '../staff/StaffChat'
import { StaffShell } from '../staff/StaffShell'
import { StaffOrderForm } from '../staff/StaffOrderForm'
import { TicketItems } from '../staff/TicketItems'
import { minutesSince, PAY_METHODS, upsertById } from '../staff/roles'
import { beep, useSound } from '../staff/sound'
import { SoundUnlock } from '../staff/SoundUnlock'
import { ShiftBar } from '../staff/ShiftBar'
import { CashRegisterPicker, withRegister } from '../staff/cashRegister'
import { TablesTab } from './TablesTab'
import { StaffRequests, useStaffRequests } from '../staff/StaffRequests'
import { problemText } from '../../api/problem'

type Ticket = OrderSchemas['KitchenTicket']
type Tab = 'tables' | 'ready' | 'table' | 'order' | 'requests' | 'chat'
const TABS: { id: Tab; label: string }[] = [
  { id: 'tables', label: 'waiter.tabTables' },
  { id: 'requests', label: 'waiter.tabRequests' },
  { id: 'chat', label: 'staffChat.title' },
  { id: 'ready', label: 'waiter.tabReady' },
  { id: 'table', label: 'waiter.tabTable' },
  { id: 'order', label: 'waiter.tabOrder' },
]

/**
 * Официант /waiter (ТЗ С6а, дизайн V2-Waiter): телефон. Смена и столы зала (R1, ТЗ v1.0 §6.3–6.4). К подаче своего зала (/topic/waiter/{hallId}) → «Подано»,
 * счёт стола по точкам и «Оплачено» нал/карта/QR, заказ за гостя у стола.
 */
export function WaiterPage() {
  const { t } = useTranslation()
  const { hallId } = useClaims()
  const queryClient = useQueryClient()
  const [tab, setTab] = useState<Tab>('tables')
  const [sound, setSound, soundLocked, unlockSound] = useSound('fc-waiter-sound')
  const [notice, setNotice] = useState('')
  const [orderTable, setOrderTable] = useState('')

  const ready = useQuery({ queryKey: ['waiter', 'ready'], queryFn: () => api<Ticket[]>('order', '/api/waiter/ready'), refetchInterval: 60_000 })
  useStomp<Ticket>(hallId ? `/topic/waiter/${hallId}` : null, (ticket) => {
    const isReady = ticket.status === 'READY' && ticket.serveToTable
    // R3: кухня продлила время — официант узнаёт стол, новое время и причину (гостю причина не показывается)
    if (ticket.status === 'COOKING' && ticket.etaReason && ticket.delayedAt && minutesSince(ticket.delayedAt) < 1) {
      setNotice(t('waiter.delayed', { table: ticket.tableNumber ?? '—', n: ticket.etaMinutes ?? 0, reason: ticket.etaReason }))
    }
    if (sound && isReady && !ready.data?.some((x) => x.id === ticket.id)) beep()
    queryClient.setQueryData<Ticket[]>(['waiter', 'ready'], (list = []) => (isReady ? upsertById(list, ticket) : list.filter((x) => x.id !== ticket.id)))
    void queryClient.invalidateQueries({ queryKey: ['waiter', 'bill'] })
    void queryClient.invalidateQueries({ queryKey: ['visits'] })
  }, { onConnect: () => void queryClient.invalidateQueries({ queryKey: ['waiter'] }) })

  const count = ready.data?.length ?? 0
  const requests = useStaffRequests()
  return (
    <StaffShell
      title={t('waiter.title')}
      actions={
        <button type="button" aria-pressed={sound} onClick={() => setSound(!sound)} className={`btn ${sound ? 'bg-cream text-brand' : 'border border-cream/60'}`}>
          <Icon name={sound ? 'bell' : 'bellOff'} /> <span className="ml-2">{t('staff.sound')}</span>
        </button>
      }
    >
      <SoundUnlock locked={soundLocked} onUnlock={unlockSound} />
      <ShiftBar />
      <CashRegisterPicker />
      {!hallId && <p role="alert" className="p-4">{t('waiter.noHall')}</p>}
      {/* переключатели разделов (aria-pressed), а не ARIA tabs: так честнее без tabpanel и стрелок */}
      <nav aria-label={t('waiter.title')} className="flex gap-1 overflow-x-auto bg-white px-2">
        {TABS.map(({ id, label }) => (
          <button key={id} type="button" aria-pressed={tab === id} onClick={() => setTab(id)} className={`min-h-12 shrink-0 px-3 font-semibold ${tab === id ? 'border-b-4 border-brand text-brand' : 'text-muted'}`}>
            {t(label)}{id === 'ready' && count > 0 && ` · ${count}`}{id === 'requests' && requests.incoming > 0 && ` · ${requests.incoming}`}
          </button>
        ))}
      </nav>
      <main className="p-4">
        {notice && <p role="status" className="mb-3 rounded-xl bg-st-ready p-3 text-st-ready-ink">{notice}</p>}
        {tab === 'tables' && <TablesTab onAddOrder={(table) => { setOrderTable(table); setTab('order') }} />}
        {tab === 'ready' && <ReadyList tickets={ready.data} query={ready} />}
        {tab === 'chat' && <StaffChat />}
        {tab === 'requests' && <StaffRequests query={requests.query} />}
        {tab === 'table' && <TableBill />}
        {tab === 'order' && (
          <StaffOrderForm
            key={orderTable}
            initialTable={orderTable}
            type="DINE_IN"
            endpoint="/api/orders"
            markPaidPath={(id) => `/api/waiter/orders/${id}/mark-paid`}
            onDone={(order) => setNotice(t('staffOrder.done', { number: order.number }))}
          />
        )}
      </main>
    </StaffShell>
  )
}

function ReadyList({ tickets, query }: { tickets: Ticket[] | undefined; query: { isLoading: boolean; error: unknown; refetch: () => unknown } }) {
  const { t } = useTranslation()
  const l = useLocalized()
  const queryClient = useQueryClient()
  const served = useMutation({
    mutationFn: (id: number) => api<Ticket>('order', `/api/waiter/venue-orders/${id}/served`, { method: 'POST' }),
    onSuccess: (_, id) => queryClient.setQueryData<Ticket[]>(['waiter', 'ready'], (list = []) => list.filter((x) => x.id !== id)),
  })
  const sorted = [...(tickets ?? [])].sort((a, b) => (a.readyAt ?? '').localeCompare(b.readyAt ?? ''))
  return (
    <>
      <QueryState isLoading={query.isLoading} error={query.error} onRetry={() => void query.refetch()} />
      {served.error && <p role="alert" className="mb-3 rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(served.error, t)}</p>}
      {tickets && sorted.length === 0 && <p className="text-muted">{t('staff.emptyReady')}</p>}
      <ul className="grid gap-3">
        {sorted.map((ticket) => (
          <li key={ticket.id} className="rounded-2xl bg-white p-4">
            <div className="flex flex-wrap items-baseline gap-2">
              <span className="text-2xl font-semibold">{t('staff.table', { n: ticket.tableNumber ?? '—' })}</span>
              <span className="rounded-full bg-peach px-2 text-sm font-semibold">{l(ticket.venueName)}</span>
              <span className="text-sm text-muted">{ticket.orderNumber} · {t('waiter.readyAgo', { n: minutesSince(ticket.readyAt) })}</span>
            </div>
            <TicketItems items={ticket.items} />
            <button type="button" disabled={served.isPending} onClick={() => served.mutate(ticket.id)} className="btn btn-ok mt-3 min-h-13 w-full">{t('waiter.served')}</button>
          </li>
        ))}
      </ul>
    </>
  )
}

function TableBill() {
  const { t } = useTranslation()
  const l = useLocalized()
  const money = useMoney()
  const queryClient = useQueryClient()
  const [input, setInput] = useState('')
  const [table, setTable] = useState('')
  const bill = useQuery({
    queryKey: ['waiter', 'bill', table],
    queryFn: () => api<OrderSchemas['Bill']>('order', `/api/waiter/tables/${encodeURIComponent(table)}/bill`),
    enabled: !!table,
  })
  const pay = useMutation({
    mutationFn: ({ id, method }: { id: number; method: string }) => api('order', `/api/waiter/orders/${id}/mark-paid`, { method: 'POST', body: JSON.stringify(withRegister({ method })) }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['waiter', 'bill'] }),
  })
  return (
    <>
      <form
        className="flex items-end gap-2"
        onSubmit={(e) => {
          e.preventDefault()
          setTable(input.trim())
        }}
      >
        <label className="flex-1 font-medium">{t('waiter.tableNumber')}
          <input value={input} onChange={(e) => setInput(e.target.value)} required placeholder="1-07" className="field mt-1" />
        </label>
        <button type="submit" className="btn btn-primary">{t('waiter.show')}</button>
      </form>
      <QueryState isLoading={bill.isLoading} error={bill.error} onRetry={() => void bill.refetch()} />
      {pay.error && <p role="alert" className="mt-3 rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(pay.error, t)}</p>}
      {bill.data && (
        <section aria-label={t('staff.table', { n: bill.data.tableNumber })} className="mt-4 rounded-2xl bg-white p-4">
          <h2 className="text-xl font-semibold">{t('staff.table', { n: bill.data.tableNumber })}</h2>
          {bill.data.orders.length === 0 ? (
            <p className="text-muted">{t('waiter.billEmpty')}</p>
          ) : (
            <>
              <ul className="mt-2">
                {bill.data.byVenue.map((v) => (
                  <li key={v.venueId} className="flex justify-between py-1"><span>{l(v.venueName)}</span><span className="tabular-nums">{money(v.amount)}</span></li>
                ))}
              </ul>
              <p className="mt-1 flex justify-between border-t pt-2 text-lg font-semibold"><span>{t('staff.total')}</span><span className="tabular-nums">{money(bill.data.total)}</span></p>
              {bill.data.orders.map((order) => (
                <div key={order.id} className="mt-4">
                  <p className="font-semibold">{order.number} · {money(order.total)}</p>
                  <div role="group" aria-label={`${t('staff.paid')} ${order.number}`} className="mt-2 grid grid-cols-3 gap-2">
                    {PAY_METHODS.map((method) => (
                      <button key={method} type="button" disabled={pay.isPending} onClick={() => pay.mutate({ id: order.id, method })} className="btn btn-primary min-h-12">
                        {t(`payMethod.${method}`)}
                      </button>
                    ))}
                  </div>
                </div>
              ))}
            </>
          )}
        </section>
      )}
    </>
  )
}
