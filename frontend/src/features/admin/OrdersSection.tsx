import { useState } from 'react'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas, type Schemas } from '../../api/client'
import { bishkekParts, hhmm } from '../../components/bishkekTime'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { useMoney } from '../../components/useMoney'
import { SelectField, TextField } from './Fields'

type OrderPage = { items: OrderSchemas['Order'][]; page: number; totalPages: number; totalElements: number }

const STATUSES: OrderSchemas['OrderStatus'][] = ['AWAITING_PAYMENT', 'ACTIVE', 'READY_FOR_DELIVERY', 'OUT_FOR_DELIVERY', 'COMPLETED', 'CANCELLED']
const TYPES: OrderSchemas['OrderType'][] = ['DINE_IN', 'PICKUP', 'PREORDER', 'DELIVERY']
const SOURCES: OrderSchemas['OrderSource'][] = ['WEB', 'QR', 'STAFF', 'GLOVO', 'YANDEX']
const SIZE = 20

/**
 * Все заказы фуд-холла /admin/orders (ЛР 5: фильтры на сервере через Specification): точка, статус, тип, канал,
 * дни и последние цифры телефона; страницы по 20, свежие сверху. Любой фильтр возвращает на первую страницу.
 * Менеджер (/manage/orders) передаёт свою точку: выбора точки нет, сервер всё равно сверяет её с токеном.
 */
export function OrdersSection({ venueId, title }: { venueId?: number; title?: string } = {}) {
  const { t } = useTranslation()
  const money = useMoney()
  const localized = useLocalized()
  const [filters, setFilters] = useState({ venueId: venueId ? String(venueId) : '', status: '', type: '', source: '', from: '', to: '', phone: '' })
  const [page, setPage] = useState(0)
  const venues = useQuery({
    queryKey: ['admin', '/api/admin/venues', ''],
    queryFn: () => api<Schemas['Venue'][]>('core', '/api/admin/venues'),
    enabled: !venueId,
  }).data ?? []
  const phoneOk = filters.phone === '' || /^\d{4,12}$/.test(filters.phone)

  const params = new URLSearchParams({ page: String(page), size: String(SIZE) })
  Object.entries(filters).forEach(([k, v]) => v && params.set(k, v))
  const path = `/api/admin/orders?${params}`
  const orders = useQuery({
    queryKey: ['admin-orders', path],
    queryFn: () => api<OrderPage>('order', path),
    enabled: phoneOk,
    placeholderData: keepPreviousData,
  })

  const set = (key: keyof typeof filters) => (value: string) => {
    setFilters((f) => ({ ...f, [key]: value }))
    setPage(0)
  }
  const when = (iso: string) => {
    const p = bishkekParts(Date.parse(iso))
    return `${p.date.slice(8)}.${p.date.slice(5, 7)} ${hhmm(p.minutes)}`
  }

  return (
    <section aria-labelledby="admin-section">
      <h2 id="admin-section" className="mb-4 text-2xl font-semibold">{title ?? t('admin.orders')}</h2>
      <div className="mb-4 grid gap-3 rounded-2xl bg-white p-4 sm:grid-cols-2 lg:grid-cols-4">
        {!venueId && (
          <SelectField label={t('admin.venue')} value={filters.venueId} onChange={set('venueId')}>
            <option value="">{t('admin.allVenues')}</option>
            {venues.map((v) => <option key={v.id} value={v.id}>{localized(v.name)}</option>)}
          </SelectField>
        )}
        <SelectField label={t('admin.status')} value={filters.status} onChange={set('status')}>
          <option value="">{t('admin.anyStatus')}</option>
          {STATUSES.map((s) => <option key={s} value={s}>{t(`orderStatus.${s}`)}</option>)}
        </SelectField>
        <SelectField label={t('admin.type')} value={filters.type} onChange={set('type')}>
          <option value="">{t('admin.anyType')}</option>
          {TYPES.map((s) => <option key={s} value={s}>{t(`orderType.${s}`)}</option>)}
        </SelectField>
        <SelectField label={t('admin.source')} value={filters.source} onChange={set('source')}>
          <option value="">{t('admin.anySource')}</option>
          {SOURCES.map((s) => <option key={s} value={s}>{t(`orderSource.${s}`)}</option>)}
        </SelectField>
        <TextField label={t('admin.from')} type="date" value={filters.from} max={filters.to || undefined} onChange={set('from')} />
        <TextField label={t('admin.to')} type="date" value={filters.to} min={filters.from || undefined} onChange={set('to')} />
        <TextField label={t('admin.phoneDigits')} inputMode="numeric" value={filters.phone} onChange={set('phone')}
          aria-invalid={!phoneOk} maxLength={12} />
      </div>
      <QueryState isLoading={orders.isLoading} error={orders.error} onRetry={() => void orders.refetch()} />
      {orders.data && (orders.data.items.length === 0 ? (
        <p className="rounded-2xl bg-white p-4 text-muted">{t('admin.noOrders')}</p>
      ) : (
        <>
          <div className="overflow-x-auto rounded-2xl bg-white">
            <table className="w-full text-left">
              <thead className="bg-st-new text-sm">
                <tr>
                  {['number', 'when', 'venue', 'type', 'status', 'payment', 'total'].map((c) => <th key={c} scope="col" className="p-3">{t(`admin.${c}`)}</th>)}
                </tr>
              </thead>
              <tbody>
                {orders.data.items.map((o) => (
                  <tr key={o.id} className="border-t border-st-new">
                    <td className="p-3 font-semibold tabular-nums">{o.number}</td>
                    <td className="p-3 tabular-nums">{when(o.createdAt)}</td>
                    <td className="p-3">{o.venueOrders.map((v) => localized(v.venueName)).join(', ')}</td>
                    <td className="p-3">{t(`orderType.${o.type}`)}{o.source !== 'WEB' && ` · ${t(`orderSource.${o.source}`)}`}</td>
                    <td className="p-3">{t(`orderStatus.${o.status}`)}</td>
                    <td className="p-3">{t(`payStatus.${o.paymentStatus}`)}</td>
                    <td className="p-3 text-right tabular-nums">{money(o.total)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <nav aria-label={t('admin.pages')} className="mt-3 flex flex-wrap items-center gap-3">
            <button type="button" className="btn btn-secondary" disabled={page === 0} onClick={() => setPage((p) => p - 1)}>{t('admin.prevPage')}</button>
            <span className="tabular-nums">{t('admin.pageOf', { page: orders.data.page + 1, total: orders.data.totalPages })} · {t('admin.found', { count: orders.data.totalElements })}</span>
            <button type="button" className="btn btn-secondary" disabled={page + 1 >= orders.data.totalPages} onClick={() => setPage((p) => p + 1)}>{t('admin.nextPage')}</button>
          </nav>
        </>
      ))}
    </section>
  )
}
