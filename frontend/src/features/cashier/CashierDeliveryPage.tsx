import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'
import { QueryState } from '../../components/QueryState'
import { useMoney } from '../../components/useMoney'
import { useStomp } from '../../ws/useStomp'
import { StaffShell } from '../staff/StaffShell'
import { CashierStaffButtons, CashierTabs } from './CashierBookingsPage'
import { useCashierShiftOpen } from './CashShiftPanel'
import { problemText } from '../../api/problem'

type Order = OrderSchemas['Order']
type Courier = OrderSchemas['Courier']

/**
 * Касса → «Доставка» /cashier/delivery (ТЗ §3, С4, AT-08): готовые к отправке и в пути. Готов — выбрать активного
 * курьера → «Отправить» (READY_FOR_DELIVERY → OUT_FOR_DELIVERY, гость видит курьера). В пути — курьер позвонил →
 * «Доставлено». Наличные курьеру: сначала «Оплачено», потом «Доставлено» (решение AT-00 №13).
 */
export function CashierDeliveryPage() {
  const { t } = useTranslation()
  const money = useMoney()
  const queryClient = useQueryClient()
  const orders = useQuery({
    queryKey: ['cashier', ''],
    queryFn: () => api<Order[]>('order', '/api/cashier/orders'),
    refetchInterval: 60_000,
  })
  const couriers = useQuery({
    queryKey: ['couriers', 'active'],
    queryFn: () => api<Courier[]>('order', '/api/admin/couriers?active=true'),
  })
  const resync = () => void queryClient.invalidateQueries({ queryKey: ['cashier'] })
  useStomp<Order>('/topic/cashier', resync, { onConnect: resync })
  const act = useMutation({
    mutationFn: ({ id, path, body }: { id: number; path: string; body?: unknown }) =>
      api<Order>('order', `/api/cashier/orders/${id}/${path}`, { method: 'POST', body: body ? JSON.stringify(body) : undefined }),
    onSuccess: resync,
  })
  const [chosen, setChosen] = useState<Record<number, string>>({})
  const delivery = (orders.data ?? []).filter((o) => o.type === 'DELIVERY')
  const ready = delivery.filter((o) => o.status === 'READY_FOR_DELIVERY')
  const out = delivery.filter((o) => o.status === 'OUT_FOR_DELIVERY')
  const cooking = delivery.filter((o) => o.status === 'ACTIVE' || o.status === 'AWAITING_PAYMENT')

  const shiftOpen = useCashierShiftOpen()
  const card = (o: Order, actions: React.ReactNode) => (
    <li key={o.id} className="rounded-xl bg-white p-3">
      <div className="flex justify-between gap-2">
        <span className="font-semibold tabular-nums">{o.number}</span>
        <span className="font-semibold tabular-nums">{money(o.total)}</span>
      </div>
      <p className="text-sm">{o.delivery?.address}{o.delivery?.apartment ? `, ${t('delivery.apt', { n: o.delivery.apartment })}` : ''}</p>
      <p className="text-sm text-muted">{o.customerName} · {o.phone} · {o.paymentStatus === 'PAID' ? t('delivery.paid') : t('delivery.unpaid')}</p>
      {o.delivery?.courier && <p className="text-sm">{t('delivery.courier', { name: o.delivery.courier.name, phone: o.delivery.courier.phone })}</p>}
      <div className="mt-2 flex flex-wrap items-center gap-2">{actions}</div>
    </li>
  )

  return (
    <StaffShell title={t('cashier.title')} actions={<><CashierTabs /><CashierStaffButtons /></>}>
      <div className="grid gap-6 p-4 lg:grid-cols-3 lg:p-8">
        <QueryState isLoading={orders.isLoading} error={orders.error} onRetry={resync} />
        {act.error && <p role="alert" className="rounded-xl bg-st-cancel p-3 text-st-cancel-ink lg:col-span-3">{problemText(act.error, t)}</p>}
        {couriers.error && <p role="alert" className="rounded-xl bg-white p-3 lg:col-span-3">{t('delivery.noCouriers')}</p>}
        {/* колонки по ходу работы: готовятся → готовы к отправке → в пути */}
        <section aria-labelledby="d-cooking">
          <h2 id="d-cooking" className="mb-2 text-lg font-semibold">{t('delivery.cooking')} · {cooking.length}</h2>
          <ul className="grid gap-2">{cooking.map((o) => card(o, null))}{cooking.length === 0 && <li className="text-muted">{t('delivery.none')}</li>}</ul>
        </section>
        <section aria-labelledby="d-ready">
          <h2 id="d-ready" className="mb-2 text-lg font-semibold">{t('delivery.ready')} · {ready.length}</h2>
          <ul className="grid gap-2">
            {ready.map((o) => card(o, (
              <>
                <select aria-label={t('delivery.chooseCourier', { number: o.number })} className="field w-auto" value={chosen[o.id] ?? ''}
                  onChange={(e) => setChosen((c) => ({ ...c, [o.id]: e.target.value }))}>
                  <option value="">{t('delivery.courierPlaceholder')}</option>
                  {couriers.data?.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
                </select>
                <button type="button" className="btn btn-primary" disabled={!chosen[o.id] || act.isPending}
                  onClick={() => act.mutate({ id: o.id, path: 'assign-courier', body: { courierId: Number(chosen[o.id]) } })}>
                  {t('delivery.send')}
                </button>
              </>
            )))}
            {ready.length === 0 && <li className="text-muted">{t('delivery.none')}</li>}
          </ul>
        </section>
        <section aria-labelledby="d-out">
          <h2 id="d-out" className="mb-2 text-lg font-semibold">{t('delivery.out')} · {out.length}</h2>
          <ul className="grid gap-2">
            {out.map((o) => card(o, (
              <>
                {o.paymentStatus !== 'PAID' && (
                  <button type="button" className="btn btn-secondary" disabled={act.isPending || !shiftOpen} title={shiftOpen ? undefined : t('cashShift.closedHint')}
                    onClick={() => act.mutate({ id: o.id, path: 'mark-paid', body: { method: 'CASH' } })}>{t('delivery.markPaid')}</button>
                )}
                <button type="button" className="btn btn-primary" disabled={o.paymentStatus !== 'PAID' || act.isPending}
                  onClick={() => act.mutate({ id: o.id, path: 'delivered' })}>{t('delivery.delivered')}</button>
              </>
            )))}
            {out.length === 0 && <li className="text-muted">{t('delivery.none')}</li>}
          </ul>
        </section>
      </div>
    </StaffShell>
  )
}
