import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'
import { ReasonDialog } from '../../components/Dialog'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { useMoney } from '../../components/useMoney'
import { useStomp } from '../../ws/useStomp'
import { StaffChatButton } from '../staff/StaffChat'
import { StaffTasksButton } from '../staff/StaffRequests'
import { StaffShell } from '../staff/StaffShell'
import { StaffOrderForm } from '../staff/StaffOrderForm'
import { PAY_METHODS } from '../staff/roles'
import { CashierTabs } from './CashierBookingsPage'
import { CashShiftPanel, useCashierShiftOpen } from './CashShiftPanel'
import { problemText } from '../../api/problem'

type Order = OrderSchemas['Order']
type Action = { path: string; body?: unknown }

/**
 * Касса /cashier (ТЗ §3 «Касса», дизайн V2-Cashier): ноутбук. Список слева (поиск по номеру и телефону), деталь справа:
 * оплачено нал/карта/QR, отмена неоплаченного с причиной, возврат оплаченного, новый заказ за гостя «с собой».
 * Изменения любых заказов — /topic/cashier. Брони — вкладка /cashier/bookings (AT-12c), доставка — AT-13b.
 */
export function CashierPage() {
  const { t } = useTranslation()
  const money = useMoney()
  const queryClient = useQueryClient()
  const [input, setInput] = useState('')
  const [q, setQ] = useState('')
  const [selectedId, setSelectedId] = useState<number | null>(null)
  const [creating, setCreating] = useState<false | 'regular' | 'external'>(false)
  const title = t(creating === 'external' ? 'externalOrder.title' : 'cashier.newOrder')
  const [notice, setNotice] = useState('')

  const orders = useQuery({
    queryKey: ['cashier', q],
    queryFn: () => api<Order[]>('order', `/api/cashier/orders${q ? `?q=${encodeURIComponent(q)}` : ''}`),
    refetchInterval: 60_000, // страховка от потерянных событий WS
  })
  const resync = () => void queryClient.invalidateQueries({ queryKey: ['cashier'] })
  useStomp<Order>('/topic/cashier', resync, { onConnect: resync })
  const selected = orders.data?.find((o) => o.id === selectedId) ?? null

  return (
    <StaffShell
      title={t('cashier.title')}
      actions={
        <>
          <CashierTabs />
          <StaffChatButton />
          <StaffTasksButton />
          <button type="button" onClick={() => setCreating('regular')} className="btn bg-cream text-brand">{t('cashier.newOrder')}</button>
          <button type="button" onClick={() => setCreating('external')} className="btn bg-cream text-brand">{t('externalOrder.title')}</button>
        </>
      }
    >
      <div className="grid gap-4 p-4 lg:grid-cols-[2fr_3fr] lg:p-8">
        <section aria-label={t('cashier.title')}>
          <CashShiftPanel />
          <form
            role="search"
            className="flex items-end gap-2"
            onSubmit={(e) => {
              e.preventDefault()
              setQ(input.trim())
            }}
          >
            <label className="flex-1 font-medium">{t('cashier.search')}
              <input type="search" value={input} onChange={(e) => setInput(e.target.value)} maxLength={20} placeholder="F-0142" className="field mt-1" />
            </label>
            <button type="submit" className="btn btn-primary">{t('cashier.find')}</button>
          </form>
          <QueryState isLoading={orders.isLoading} error={orders.error} onRetry={() => void orders.refetch()} />
          {orders.data?.length === 0 && <p className="mt-3 text-muted">{t('cashier.empty')}</p>}
          <ul className="mt-3 grid gap-2">
            {orders.data?.map((order) => (
              <li key={order.id}>
                <button
                  type="button"
                  aria-pressed={order.id === selectedId}
                  onClick={() => {
                    setSelectedId(order.id)
                    setCreating(false)
                  }}
                  className={`grid w-full grid-cols-[auto_1fr_auto] items-center gap-x-3 rounded-xl p-3 text-left ${order.id === selectedId ? 'bg-peach ring-2 ring-brand' : 'bg-white'}`}
                >
                  <span className="font-semibold tabular-nums">{order.number}</span>
                  <span className="text-sm text-muted">{t(`orderType.${order.type}`)} · {t(`orderStatus.${order.status}`)}</span>
                  <span className="text-right font-semibold tabular-nums">{money(order.total)}</span>
                  {order.externalRef && <span className="col-span-3 font-semibold break-all">{t(`orderSource.${order.source}`)} №{order.externalRef}</span>}
                  <span className={`col-span-3 text-sm ${order.paymentStatus === 'PAID' ? 'text-st-ready-ink' : 'text-st-cooking-ink'}`}>{t(`payStatus.${order.paymentStatus}`)}</span>
                </button>
              </li>
            ))}
          </ul>
        </section>
        <section aria-label={creating ? title : selected ? selected.number : t('cashier.select')}>
          {notice && <p role="status" className="mb-3 rounded-xl bg-st-ready p-3 text-st-ready-ink">{notice}</p>}
          {creating ? (
            <>
              <div className="mb-3 flex items-center justify-between">
                <h2 className="text-xl font-semibold">{title}</h2>
                <button type="button" onClick={() => setCreating(false)} className="btn btn-secondary">{t('cashier.close')}</button>
              </div>
              <StaffOrderForm
                type="PICKUP"
                key={creating}
                endpoint={creating === 'external' ? '/api/cashier/external-orders' : '/api/cashier/orders'}
                onDone={(order) => {
                  setNotice(t('staffOrder.done', { number: order.number }))
                  setCreating(false)
                  setSelectedId(order.id)
                  void queryClient.invalidateQueries({ queryKey: ['cashier'] })
                }}
              />
            </>
          ) : selected ? (
            <OrderDetail key={selected.id} order={selected} />
          ) : (
            <p className="text-muted">{t('cashier.select')}</p>
          )}
        </section>
      </div>
    </StaffShell>
  )
}

function OrderDetail({ order }: { order: Order }) {
  const { t } = useTranslation()
  const l = useLocalized()
  const money = useMoney()
  const queryClient = useQueryClient()
  const [dialog, setDialog] = useState<'cancel' | 'refund' | null>(null)
  const action = useMutation({
    mutationFn: ({ path, body }: Action) => api<Order>('order', path, { method: 'POST', body: body ? JSON.stringify(body) : undefined }),
    onSuccess: () => {
      setDialog(null)
      void queryClient.invalidateQueries({ queryKey: ['cashShift'] })
      return queryClient.invalidateQueries({ queryKey: ['cashier'] })
    },
  })
  const openDialog = (next: 'cancel' | 'refund' | null) => {
    action.reset()
    setDialog(next)
  }
  const closed = order.status === 'CANCELLED' || order.status === 'COMPLETED'
  const shiftOpen = useCashierShiftOpen()
  const unpaid = order.paymentStatus === 'UNPAID' || order.paymentStatus === 'PENDING'
  const base = `/api/cashier/orders/${order.id}`

  return (
    <article className="rounded-2xl bg-white p-6">
      <h2 className="text-2xl font-semibold tabular-nums">{order.number}</h2>
      <p className="text-muted">
        {t(`orderType.${order.type}`)} · {t(`orderStatus.${order.status}`)}
        {order.tableNumber && ` · ${t('staff.table', { n: order.tableNumber })}`}
      </p>
      <p className="mt-2">{t('cashier.customer')}: {order.customerName}{order.phone && <> · {t('cashier.phone')}: <a href={`tel:${order.phone}`}>{order.phone}</a></>}</p>
      {order.comment && <p className="mt-1 italic">«{order.comment}»</p>}
      {order.venueOrders.map((vo) => (
        <div key={vo.id} className="mt-4">
          <p className="flex justify-between font-semibold">
            <span><span className="rounded-full bg-peach px-2">{l(vo.venueName)}</span> {t(`voStatus.${vo.status}`)}</span>
            <span className="tabular-nums">{money(vo.subtotal)}</span>
          </p>
          <ul className="mt-1 text-sm">
            {vo.items.map((item, i) => (
              <li key={item.id ?? i} className="flex justify-between">
                <span>{item.qty} × {l(item.name)}{item.modifiers.length > 0 && ` (${item.modifiers.map((m) => m.optionName).join(', ')})`}</span>
                <span className="tabular-nums">{money(item.lineTotal)}</span>
              </li>
            ))}
          </ul>
        </div>
      ))}
      <p className="mt-4 flex justify-between border-t pt-3 text-xl font-semibold"><span>{t('staff.total')}</span><span className="tabular-nums">{money(order.total)}</span></p>
      <p className={`mt-1 font-semibold ${order.paymentStatus === 'PAID' ? 'text-st-ready-ink' : 'text-st-cooking-ink'}`}>{t(`payStatus.${order.paymentStatus}`)}</p>

      {action.error && !dialog && <p role="alert" className="mt-3 rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(action.error, t)}</p>}
      {!closed && unpaid && (
        <div role="group" aria-label={t('staff.paid')} className="mt-4 grid grid-cols-3 gap-2">
          {PAY_METHODS.map((method) => (
            // три равных способа — контурные, не три «главных»; наличные без открытой смены принять некуда
            <button key={method} type="button" disabled={action.isPending || (method === 'CASH' && !shiftOpen)} onClick={() => action.mutate({ path: `${base}/mark-paid`, body: { method } })} className="btn min-h-13 bg-white text-brand ring-2 ring-brand disabled:text-muted disabled:ring-ink/20">
              {t(`payMethod.${method}`)}
            </button>
          ))}
        </div>
      )}
      <div className="mt-3 flex gap-2">
        {!closed && unpaid && <button type="button" onClick={() => openDialog('cancel')} className="btn btn-secondary">{t('cashier.cancel')}</button>}
        {order.status !== 'CANCELLED' && order.paymentStatus === 'PAID' && <button type="button" onClick={() => openDialog('refund')} className="btn btn-secondary">{t('cashier.refund')}</button>}
      </div>
      {dialog && (
        <ReasonDialog
          title={t(dialog === 'cancel' ? 'cashier.cancelTitle' : 'cashier.refundTitle', { number: order.number })}
          required={dialog === 'cancel'}
          busy={action.isPending}
          error={action.error}
          // у возврата причина необязательна: пусто → сервер пишет «Возврат на кассе»
          onSubmit={(reason) => action.mutate({ path: `${base}/${dialog}`, body: reason ? { reason } : undefined })}
          onClose={() => openDialog(null)}
        />
      )}
    </article>
  )
}
