import { useEffect, useRef, useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas, type Schemas } from '../../api/client'
import { problemText } from '../../api/problem'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { cartTotalCents, useStaffCart } from '../../stores/cart'
import { ExternalOrderFields } from '../cashier/ExternalOrderFields'
import { DishDialog } from '../menu/DishDialog'
import { fromCents, toCents } from '../menu/money'
import { PAY_METHODS } from './roles'
import { useCashAccepted, withRegister } from './cashRegister'

interface Props {
  /** DINE_IN — официант у стола (POST /api/orders), PICKUP — касса (POST /api/cashier/orders). */
  type: 'DINE_IN' | 'PICKUP'
  endpoint: '/api/orders' | '/api/cashier/orders' | '/api/cashier/external-orders'
  /** Сразу отметить оплату после создания (официант): путь mark-paid по id заказа. */
  markPaidPath?: (orderId: number) => string
  onDone: (order: { id: number; number: string }) => void
  /** Номер стола заранее (из карточки стола официанта, R1) — не вводить второй раз. */
  initialTable?: string
}

/** Код стола из ссылки QR `…/t/{token}` или сам код. */
export function qrTokenFrom(input: string): string {
  const match = input.match(/\/t\/([^/?#\s]+)/)
  return (match ? match[1] : input).trim()
}

/**
 * Официант вводит номер стола («1-07») — core отдаёт стол своего зала с qrToken (`findWaiterTable`).
 * Ссылку из QR по-прежнему принимаем как есть.
 */
export async function resolveTableToken(input: string): Promise<string> {
  if (/\/t\//.test(input)) return qrTokenFrom(input)
  const table = await api<Schemas['Table']>('core', `/api/waiter/tables?number=${encodeURIComponent(input.trim())}`)
  return table.qrToken
}

/**
 * Заказ за гостя (ТЗ §3 «Кассовый заказ», дизайн V2-WaiterOrder): меню точек вкладками, тот же лист блюда,
 * что у гостя (DishDialog + корзина), имя и телефон гостя. Оплата — наличными на месте (`CASH`).
 */
export function StaffOrderForm({ type, endpoint, markPaidPath, onDone, initialTable = '' }: Props) {
  const { t, i18n } = useTranslation()
  const external = endpoint === '/api/cashier/external-orders'
  const [source, setSource] = useState<OrderSchemas['ExternalOrderRequest']['source']>('GLOVO')
  const [reference, setReference] = useState('')
  const l = useLocalized()
  const { lines, add, setQty, clear } = useStaffCart()
  const [slug, setSlug] = useState('')
  const [dish, setDish] = useState<Schemas['Dish'] | null>(null)
  const [form, setForm] = useState({ customerName: '', phone: '+996', table: initialTable, comment: '', consent: false, payNow: '' })
  const [idempotencyKey, setIdempotencyKey] = useState(() => crypto.randomUUID())
  // R3b: курс подачи по строке корзины (0 — сразу); только заказ за столом
  const [courses, setCourses] = useState<Record<string, number>>({})
  const [search, setSearch] = useState('')
  // плашка «К заказу» нужна, пока сама корзина не на экране
  const cartRef = useRef<HTMLFormElement>(null)
  const [cartVisible, setCartVisible] = useState(false)
  useEffect(() => {
    const el = cartRef.current
    if (!el || typeof IntersectionObserver === 'undefined') return
    const io = new IntersectionObserver(([e]) => setCartVisible(e.isIntersecting))
    io.observe(el)
    return () => io.disconnect()
  }, [])
  const cashAccepted = useCashAccepted()
  // за столом имя гостя не нужно: без него заказ подписываем столом (сервер требует имя)
  const nameOptional = type === 'DINE_IN' || external
  // согласие на данные спрашиваем, только когда есть данные — телефон гостя
  const hasPhone = form.phone.length > 4

  const venues = useQuery({ queryKey: ['venues'], queryFn: () => api<Schemas['Venue'][]>('core', '/api/venues') })
  const activeSlug = slug || venues.data?.[0]?.slug || ''
  const menu = useQuery({
    queryKey: ['menu', activeSlug],
    queryFn: () => api<Schemas['Menu']>('core', `/api/venues/${encodeURIComponent(activeSlug)}/menu`),
    enabled: !!activeSlug,
  })

  const submit = useMutation({
    mutationFn: async () => {
      const body = {
        type,
        ...(type === 'DINE_IN' ? { tableQrToken: await resolveTableToken(form.table), serveToTable: true } : {}),
        items: lines.map((line) => ({ dishId: line.dishId, qty: line.qty, optionIds: line.optionIds, ...(type === 'DINE_IN' && courses[line.key] ? { course: courses[line.key] } : {}) })),
        customerName: form.customerName.trim() || (type === 'DINE_IN' ? t('staff.table', { n: form.table.trim() }) : ''),
        // телефон необязателен: заказ за гостя без телефона (ТЗ С7)
        phone: form.phone.length > 4 ? form.phone : null,
        paymentMethod: 'CASH',
        lang: i18n.language === 'kg' ? 'kg' : 'ru',
        comment: form.comment.trim() || null,
        consent: true,
      }
      if (external) {
        const request: OrderSchemas['ExternalOrderRequest'] = {
          source, externalRef: reference.trim(), items: body.items,
          customerName: body.customerName || null, phone: body.phone,
        }
        return api<OrderSchemas['Order']>('order', endpoint, { method: 'POST', body: JSON.stringify(request) })
      }
      // ключ на попытку и у кассы (ТЗ v1.0 §6.7): повтор после обрыва сети не создаёт второй заказ
      const headers = { 'Idempotency-Key': idempotencyKey }
      const order = await api<OrderSchemas['PublicOrder']>('order', endpoint, { method: 'POST', headers, body: JSON.stringify(body) })
      if (form.payNow && markPaidPath) {
        await api('order', markPaidPath(order.id), { method: 'POST', body: JSON.stringify(withRegister({ method: form.payNow })) })
      }
      return order
    },
    onSuccess: (order) => {
      clear()
      setCourses({})
      setForm((f) => ({ ...f, customerName: '', phone: '+996', comment: '', consent: false, payNow: '' }))
      setIdempotencyKey(crypto.randomUUID())
      onDone(order)
    },
  })
  const set = (patch: Partial<typeof form>) => setForm((f) => ({ ...f, ...patch }))

  return (
    <div className="grid gap-4 pb-20 lg:grid-cols-[3fr_2fr] lg:items-start lg:pb-0">
      <section aria-label={t('staffOrder.venue')} className="min-w-0">
        <QueryState isLoading={venues.isLoading} error={venues.error} onRetry={() => void venues.refetch()} />
        <div role="group" aria-label={t('staffOrder.venue')} className="flex flex-wrap gap-2">
          {venues.data?.map((v) => (
            <button key={v.id} type="button" aria-pressed={v.slug === activeSlug} onClick={() => setSlug(v.slug)} className={`btn ${v.slug === activeSlug ? 'btn-primary' : 'btn-secondary'}`}>
              {l(v.name)}
            </button>
          ))}
        </div>
        <QueryState isLoading={menu.isLoading} error={menu.error} onRetry={() => void menu.refetch()} />
        {/* ~150 блюд у KESE: без поиска официант листает весь список */}
        <input type="search" value={search} onChange={(e) => setSearch(e.target.value)} placeholder={t('staffOrder.search')} aria-label={t('staffOrder.search')} className="field mt-3" />
        {menu.data?.categories.map((category) => ({ category, dishes: category.dishes.filter((d) => !search.trim() || l(d.name).toLowerCase().includes(search.trim().toLowerCase())) }))
          .filter(({ dishes }) => dishes.length > 0)
          .map(({ category, dishes }) => (
          <div key={category.id} className="mt-3">
            <h3 className="mb-1 font-semibold">{l(category.name)}</h3>
            <ul className="grid gap-2 sm:grid-cols-2">
              {dishes.map((d) => (
                <li key={d.id}>
                  <button type="button" disabled={!d.available} onClick={() => setDish(d)} className="flex min-h-11 w-full justify-between gap-2 rounded-xl bg-white p-3 text-left disabled:opacity-50">
                    <span>{l(d.name)}</span>
                    <span className="shrink-0 whitespace-nowrap font-semibold tabular-nums">{d.available ? t('money', { value: fromCents(toCents(d.price)) }) : t('menu.soldOut')}</span>
                  </button>
                </li>
              ))}
            </ul>
          </div>
        ))}
      </section>

      <form
        id="staff-cart"
        aria-label={t('staffOrder.cart')}
        ref={cartRef}
        className="grid min-w-0 scroll-mt-4 content-start gap-3 rounded-2xl bg-white p-4 lg:sticky lg:top-4"
        onSubmit={(e) => {
          e.preventDefault()
          submit.mutate()
        }}
      >
        <h3 className="text-lg font-semibold">{t('staffOrder.cart')}</h3>
        {lines.length === 0 && <p className="text-muted">{t('staffOrder.emptyCart')}</p>}
        <ul className="grid gap-1">
          {lines.map((line) => (
            <li key={line.key} className="flex flex-wrap items-center gap-x-2 gap-y-1">
              <span className="min-w-[8rem] flex-1">{l(line.name)}{line.optionNames.length > 0 && <span className="block text-sm text-muted">{line.optionNames.map((n) => l(n)).join(', ')}</span>}</span>
              {/* курс, −, количество, + — одной группой: на узком экране переносится целиком, а не по одной кнопке */}
              <span className="ml-auto flex items-center gap-2">
              {type === 'DINE_IN' && (
                <select aria-label={`${t('course.label')} · ${l(line.name)}`} value={courses[line.key] ?? 0} onChange={(e) => setCourses((c) => ({ ...c, [line.key]: Number(e.target.value) }))} className="field w-auto py-1">
                  {[0, 1, 2, 3].map((n) => <option key={n} value={n}>{t(`course.c${n}`)}</option>)}
                </select>
              )}
              <button type="button" aria-label={`− ${l(line.name)}`} onClick={() => setQty(line.key, line.qty - 1)} className="btn btn-secondary w-11 px-0">−</button>
              <span className="w-6 text-center tabular-nums">{line.qty}</span>
              <button type="button" aria-label={`+ ${l(line.name)}`} onClick={() => setQty(line.key, line.qty + 1)} className="btn btn-secondary w-11 px-0">+</button>
              </span>
            </li>
          ))}
        </ul>
        <p className="flex justify-between font-semibold"><span>{t('cart.total')}</span><span>{t('money', { value: fromCents(cartTotalCents(lines)) })}</span></p>
        {type === 'DINE_IN' && (
          <label className="font-medium">{t('waiter.tableNumber')}
            <input value={form.table} onChange={(e) => set({ table: e.target.value })} required placeholder="1-07" className="field mt-1" />
          </label>
        )}
        {external && <ExternalOrderFields source={source} onSource={setSource} reference={reference} onReference={setReference} />}
        <label className="font-medium">{t('staffOrder.customerName')}
          <input value={form.customerName} onChange={(e) => set({ customerName: e.target.value })} required={!nameOptional} maxLength={100} placeholder={type === 'DINE_IN' ? t('staffOrder.nameOptional') : undefined} className="field mt-1" />
        </label>
        <label className="font-medium">{t('staffOrder.phone')}
          <input type="tel" value={form.phone} onChange={(e) => set({ phone: e.target.value.replace(/[^\d+]/g, '') })} pattern="\+996(\d{9})?" className="field mt-1" />
        </label>
        {!external && <label className="font-medium">{t('staffOrder.comment')}
          <input value={form.comment} onChange={(e) => set({ comment: e.target.value })} maxLength={500} className="field mt-1" />
        </label>}
        {markPaidPath && (
          <label className="font-medium">{t('staff.paid')}
            <select value={form.payNow} onChange={(e) => set({ payNow: e.target.value })} className="field mt-1">
              <option value="">{t('staffOrder.payLater')}</option>
              {PAY_METHODS.map((m) => <option key={m} value={m} disabled={m === 'CASH' && !cashAccepted}>{t(`payMethod.${m}`)}</option>)}
            </select>
          </label>
        )}
        {!external && hasPhone && <label className="flex min-h-11 items-center gap-2">
          <input type="checkbox" checked={form.consent} onChange={(e) => set({ consent: e.target.checked })} required className="h-5 w-5" />
          {t('staffOrder.consent')}
        </label>}
        {submit.error && <p role="alert" className="rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(submit.error, t)}</p>}
        <button type="submit" disabled={submit.isPending || lines.length === 0} className="btn btn-primary min-h-13">{t('staffOrder.submit')}</button>
      </form>
      {/* на телефоне корзина под всем меню: плашка внизу ведёт к ней */}
      {lines.length > 0 && !cartVisible && (
        <a href="#staff-cart" className="btn btn-primary fixed inset-x-4 bottom-4 z-10 min-h-13 justify-between shadow-lg lg:hidden">
          <span>{t('staffOrder.toCart', { count: lines.reduce((n, x) => n + x.qty, 0) })}</span>
          <span className="tabular-nums">{t('money', { value: fromCents(cartTotalCents(lines)) })}</span>
        </a>
      )}
      {dish && <DishDialog dish={dish} venueSlug={activeSlug} onAdd={add} onClose={() => setDish(null)} />}
    </div>
  )
}
