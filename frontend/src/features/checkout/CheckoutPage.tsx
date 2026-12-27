import { useEffect, useState, useRef } from 'react'
import { keepPreviousData, useMutation, useQuery } from '@tanstack/react-query'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, ApiError, type OrderSchemas, type Schemas } from '../../api/client'
import { problemText } from '../../api/problem'
import { QueryState } from '../../components/QueryState'
import { hhmm, bishkekIso } from '../../components/bishkekTime'
import { isFullPhone, PhoneField } from '../../components/PhoneField'
import { useLocalized } from '../../components/useLocalized'
import { useMoney } from '../../components/useMoney'
import { useOnline } from '../../components/useOnline'
import { useClaims } from '../../auth/RequireRole'
import { useAuth } from '../../stores/auth'
import { useCart } from '../../stores/cart'
import { saveCartBackup } from '../../stores/cartBackup'
import { useMyOrders } from '../../stores/myOrders'
import { useCurrentTable } from '../../stores/table'
import { usePublicConfig } from '../../api/config'
import { toCents } from '../menu/money'
import { cartItems, splitErrors } from '../cart/quote'
import { preorderDays, preorderSlots } from './slots'
import { attemptKey, finishAttempt } from './attempt'

type OrderType = OrderSchemas['OrderType']
const TYPES: OrderType[] = ['DINE_IN', 'PICKUP', 'PREORDER', 'DELIVERY']
const emptyAddress = { address: '', entrance: '', floor: '', apartment: '', landmark: '' }

/**
 * Оформление `/checkout` (дизайн V2-Checkout*, V2-Consent): за столом, с собой, ко времени, доставка;
 * контакты с маской телефона, оплата онлайн или на месте, обязательное согласие на данные.
 * Итог и доставку считает сервер (quote), заказ — `POST /api/orders` с Idempotency-Key.
 */
export function CheckoutPage() {
  const { t, i18n } = useTranslation()
  const l = useLocalized()
  const money = useMoney()
  const online = useOnline()
  const navigate = useNavigate()
  const [params] = useSearchParams()
  // ТЗ v1.0 §3: за столом заказ принимает официант; «За столом» у гостя — только если владелец включил QR-заказ
  const { guestQrOrdering } = usePublicConfig()
  const currentTable = useCurrentTable()
  const table = guestQrOrdering ? currentTable : null
  const { lines, clear } = useCart()
  const loggedIn = useAuth((s) => !!s.accessToken)
  // баллы — только клиенту (ТЗ §6.9, AT-14b-loyalty): баланс со счёта, сколько списать — решает гость, лимиты проверяет quote
  const customer = useClaims().role === 'CUSTOMER'
  const loyalty = useQuery({
    queryKey: ['loyalty'],
    queryFn: () => api<{ balance: string }>('order', '/api/me/loyalty'),
    enabled: customer,
  })
  const [points, setPoints] = useState('')
  const addOrder = useMyOrders((s) => s.add)

  const wanted = params.get('type') as OrderType | null
  const types = TYPES.filter((x) => x !== 'DINE_IN' || table)
  const [type, setType] = useState<OrderType>(wanted && types.includes(wanted) ? wanted : table ? 'DINE_IN' : 'PICKUP')
  // визит за столом истёк, пока страница открыта (4 ч) — заказ уже не «За столом»
  useEffect(() => {
    if (type === 'DINE_IN' && !table) setType('PICKUP')
  }, [type, table])
  // флаг QR-заказа приходит с сервера после первого рендера: стол появился — один раз выбираем «За столом»
  const tableDefaulted = useRef(false)
  useEffect(() => {
    if (table && !wanted && !tableDefaulted.current) {
      tableDefaulted.current = true
      setType('DINE_IN')
    }
  }, [table, wanted])
  const [serveToTable, setServeToTable] = useState(true)
  const days = preorderDays()
  const [dayIndex, setDayIndex] = useState(0)
  const [slot, setSlot] = useState<number | null>(null)
  const [address, setAddress] = useState(emptyAddress)
  const [contact, setContact] = useState({ name: '', phone: '+996', comment: '' })
  const [payment, setPayment] = useState<OrderSchemas['CreateOrderRequest']['paymentMethod']>('ONLINE')
  const [consent, setConsent] = useState(false)
  const promo = params.get('promo')

  const venues = useQuery({ queryKey: ['venues'], queryFn: () => api<Schemas['Venue'][]>('core', '/api/venues') })
  const me = useQuery({ queryKey: ['me'], queryFn: () => api<Schemas['User']>('core', '/api/me'), enabled: loggedIn })
  useEffect(() => {
    if (me.data) setContact((c) => ({ ...c, name: c.name || me.data.name, phone: isFullPhone(c.phone) ? c.phone : me.data.phone }))
  }, [me.data])

  // часы нужны у КАЖДОЙ точки корзины: не загрузились или точки нет в списке — слотов нет (иначе every([]) открыл бы любое время)
  const cartVenues = venues.data ? [...new Set(lines.map((line) => line.venueSlug))].map((slug) => venues.data.find((v) => v.slug === slug)) : []
  const slots = type === 'PREORDER' && cartVenues.length > 0 && cartVenues.every((v) => !!v) ? preorderSlots(days[dayIndex], cartVenues as Schemas['Venue'][]) : []

  const delivery = type === 'DELIVERY' && address.address.trim()
    ? {
        address: address.address.trim(),
        entrance: address.entrance.trim() || null,
        floor: address.floor.trim() || null,
        apartment: address.apartment.trim() || null,
        landmark: address.landmark.trim() || null,
      }
    : null
  // quote доставки — по полному адресу: через 600 мс после ввода или сразу при уходе из поля, а не на каждую букву
  const [quotedDelivery, setQuotedDelivery] = useState(delivery)
  const deliveryJson = JSON.stringify(delivery)
  useEffect(() => {
    const timer = setTimeout(() => setQuotedDelivery(JSON.parse(deliveryJson) as typeof delivery), 600)
    return () => clearTimeout(timer)
  }, [deliveryJson])
  const commitAddress = () => setQuotedDelivery(delivery)
  const orderBody: OrderSchemas['QuoteRequest'] = {
    type,
    serveToTable: type === 'DINE_IN' ? serveToTable : true,
    tableQrToken: type === 'DINE_IN' ? table?.qrToken : null,
    scheduledAt: type === 'PREORDER' && slot !== null ? bishkekIso(days[dayIndex].date, slot) : null,
    delivery,
    items: cartItems(lines),
    promoCode: promo,
    pointsToUse: customer && Number(points) > 0 ? points.trim() : null,
  }
  const quoteBody = { ...orderBody, delivery: type === 'DELIVERY' ? quotedDelivery : null }
  // доставке нужен адрес, предзаказу — время: без них сервер ответит 400, считаем после ввода
  const ready = lines.length > 0 && (type !== 'DELIVERY' || !!quotedDelivery) && (type !== 'PREORDER' || slot !== null)
  const quote = useQuery({
    queryKey: ['quote', quoteBody],
    queryFn: () => api<OrderSchemas['Quote']>('order', '/api/orders/quote', { method: 'POST', body: JSON.stringify(quoteBody) }),
    enabled: ready,
    placeholderData: keepPreviousData,
  })
  const quoteErrors = splitErrors(quote.data?.errors)

  const submit = useMutation({
    mutationFn: () => {
      const body = JSON.stringify({
        ...orderBody,
        customerName: contact.name.trim(),
        phone: contact.phone,
        paymentMethod: payment,
        lang: i18n.language === 'kg' ? 'kg' : 'ru',
        comment: contact.comment.trim() || null,
        consent: true,
      } satisfies OrderSchemas['CreateOrderRequest'])
      return api<OrderSchemas['PublicOrder']>('order', '/api/orders', { method: 'POST', headers: { 'Idempotency-Key': attemptKey(body) }, body })
    },
    onSuccess: (order) => {
      finishAttempt()
      addOrder({ token: order.publicToken, number: order.number, createdAt: order.createdAt })
      // корзину чистим сразу: «Назад» или новая вкладка не оформят второй заказ; копия — для «Вернуть корзину» на /pay
      if (order.paymentMethod === 'ONLINE') saveCartBackup(order.publicToken, lines)
      clear()
      // replace: «Назад» с оплаты или статуса не возвращает на оформление
      navigate(
        order.paymentMethod === 'ONLINE' && order.paymentId
          ? `/pay/${order.paymentId}?token=${encodeURIComponent(order.publicToken)}`
          : `/o/${encodeURIComponent(order.publicToken)}`,
        { replace: true },
      )
    },
  })

  if (lines.length === 0) {
    return (
      <main className="flex flex-col items-center gap-4 p-8 text-center">
        <h1 className="text-2xl font-semibold">{t('cart.empty')}</h1>
        <Link to="/" className="btn btn-primary">{t('cart.toMenu')}</Link>
      </main>
    )
  }

  const submitErrors = submit.error instanceof ApiError ? splitErrors(submit.error.problem.errors) : null
  const blockingQuote = quoteErrors.byLine.size > 0 || quoteErrors.byField.size > 0
  // адрес поменяли после расчёта — ждём новый quote, чтобы гость видел верную доставку
  const addressQuoted = type !== 'DELIVERY' || deliveryJson === JSON.stringify(quotedDelivery)
  const canSubmit = consent && ready && addressQuoted && online && !submit.isPending && !!quote.data && !quote.isPlaceholderData && !blockingQuote
  const set = (patch: Partial<typeof contact>) => setContact((c) => ({ ...c, ...patch }))
  const setAddr = (patch: Partial<typeof address>) => setAddress((a) => ({ ...a, ...patch }))

  return (
    <main className="p-4 pb-36">
      <div className="flex items-center gap-2">
        <Link to="/cart" aria-label={t('checkout.backToCart')} className="flex h-11 w-11 items-center justify-center rounded-full text-xl"><span aria-hidden="true">←</span></Link>
        <h1 className="text-2xl font-semibold">{t('checkout.title')}</h1>
      </div>

      <form
        onSubmit={(e) => {
          e.preventDefault()
          if (canSubmit) submit.mutate()
        }}
        className="mt-3 grid gap-4"
      >
        <fieldset>
          <legend className="sr-only">{t('checkout.type')}</legend>
          <div className="grid grid-cols-2 gap-1 rounded-2xl bg-white p-1 sm:grid-cols-4">
            {types.map((x) => (
              <label key={x} className={`flex min-h-11 cursor-pointer items-center justify-center rounded-xl px-2 text-center text-sm font-semibold has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-brand ${type === x ? 'bg-brand text-cream' : 'text-ink'}`}>
                <input type="radio" name="type" value={x} checked={type === x} onChange={() => { setType(x); setSlot(null) }} className="sr-only" />
                {t(`checkout.types.${x}`)}
              </label>
            ))}
          </div>
        </fieldset>

        {type === 'DINE_IN' && table && (
          <fieldset className="grid gap-2 rounded-2xl bg-white p-4">
            <legend className="float-left mb-1 font-semibold">{t('table.badge', { number: table.number, hall: l(table.hallName) })}</legend>
            <Radio name="serve" checked={serveToTable} onChange={() => setServeToTable(true)} label={t('checkout.serveToTable')} />
            <Radio name="serve" checked={!serveToTable} onChange={() => setServeToTable(false)} label={t('checkout.selfPickup')} />
          </fieldset>
        )}

        {type === 'PICKUP' && (
          <p className="rounded-2xl bg-peach p-4">{t('checkout.pickupHint')}</p>
        )}

        {type === 'PREORDER' && (
          <fieldset className="grid gap-3 rounded-2xl bg-white p-4">
            <legend className="float-left font-semibold">{t('checkout.when')}</legend>
            <div className="clear-both grid grid-cols-2 gap-2">
              {days.map((d, i) => (
                <button key={d.date} type="button" aria-pressed={dayIndex === i} onClick={() => { setDayIndex(i); setSlot(null) }} className={`btn ${dayIndex === i ? 'btn-primary' : 'btn-secondary'}`}>
                  {t(i === 0 ? 'checkout.today' : 'checkout.tomorrow')}
                </button>
              ))}
            </div>
            {slots.length > 0 ? (
              <div role="radiogroup" aria-label={t('checkout.time')} className="grid grid-cols-3 gap-2 sm:grid-cols-6">
                {slots.map((m) => (
                  <label key={m} className={`flex min-h-11 cursor-pointer items-center justify-center rounded-xl font-semibold tabular-nums has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-brand ${slot === m ? 'bg-brand text-cream' : 'bg-cream'}`}>
                    <input type="radio" name="slot" checked={slot === m} onChange={() => setSlot(m)} className="sr-only" />
                    {hhmm(m)}
                  </label>
                ))}
              </div>
            ) : (
              venues.error
                ? <QueryState isLoading={false} error={venues.error} onRetry={() => void venues.refetch()} />
                : <p className="text-muted">{venues.isLoading ? t('app.loading') : t('checkout.noSlots')}</p>
            )}
            <p className="text-sm text-muted">{t('checkout.preorderHint')}</p>
            {quoteErrors.byField.has('scheduledAt') && <p role="alert" className="text-sm font-semibold text-st-cancel-ink">{quoteErrors.byField.get('scheduledAt')}</p>}
          </fieldset>
        )}

        {type === 'DELIVERY' && (
          <fieldset className="grid gap-3 rounded-2xl bg-white p-4">
            <legend className="float-left font-semibold">{t('checkout.address')}</legend>
            <label className="clear-both block font-medium">{t('checkout.street')}
              <input value={address.address} onChange={(e) => setAddr({ address: e.target.value })} onBlur={commitAddress} required maxLength={300} autoComplete="street-address" className="field mt-1" />
            </label>
            <div className="grid grid-cols-3 gap-2">
              <label className="block font-medium">{t('checkout.entrance')}
                <input value={address.entrance} onChange={(e) => setAddr({ entrance: e.target.value })} onBlur={commitAddress} inputMode="numeric" maxLength={20} className="field mt-1" />
              </label>
              <label className="block font-medium">{t('checkout.floor')}
                <input value={address.floor} onChange={(e) => setAddr({ floor: e.target.value })} onBlur={commitAddress} inputMode="numeric" maxLength={20} className="field mt-1" />
              </label>
              <label className="block font-medium">{t('checkout.apartment')}
                <input value={address.apartment} onChange={(e) => setAddr({ apartment: e.target.value })} onBlur={commitAddress} inputMode="numeric" maxLength={20} className="field mt-1" />
              </label>
            </div>
            <label className="block font-medium">{t('checkout.landmark')}
              <input value={address.landmark} onChange={(e) => setAddr({ landmark: e.target.value })} onBlur={commitAddress} maxLength={200} className="field mt-1" />
            </label>
            {!quotedDelivery && <p className="text-sm text-muted">{t('checkout.addressFirst')}</p>}
          </fieldset>
        )}

        <fieldset className="grid gap-3 rounded-2xl bg-white p-4">
          <legend className="float-left font-semibold">{t('checkout.contacts')}</legend>
          <label className="clear-both block font-medium">{t('form.name')}
            <input value={contact.name} onChange={(e) => set({ name: e.target.value })} required maxLength={100} autoComplete="name" className="field mt-1" />
          </label>
          <PhoneField value={contact.phone} onChange={(phone) => set({ phone })} />
          <label className="block font-medium">{t('checkout.comment')}
            <textarea value={contact.comment} onChange={(e) => set({ comment: e.target.value })} maxLength={500} rows={2} className="field mt-1" />
          </label>
        </fieldset>

        <fieldset className="grid gap-2 rounded-2xl bg-white p-4">
          <legend className="float-left mb-1 font-semibold">{t('checkout.payment')}</legend>
          <Radio name="payment" checked={payment === 'ONLINE'} onChange={() => setPayment('ONLINE')} label={t('checkout.payOnline')} />
          <Radio name="payment" checked={payment === 'CASH'} onChange={() => setPayment('CASH')} label={t(`checkout.payCash.${type}`)} />
        </fieldset>

        <div className="grid gap-2 rounded-2xl bg-white p-4">
          <label className="flex min-h-11 items-start gap-3 font-medium">
            <input type="checkbox" checked={consent} onChange={(e) => setConsent(e.target.checked)} required className="mt-1 h-6 w-6 shrink-0 accent-brand" />
            <span>{t('consent.label')}</span>
          </label>
          <Link to="/privacy" className="ml-9 inline-flex min-h-11 items-center font-semibold text-brand underline">{t('consent.policy')}</Link>
        </div>

        {customer && loyalty.data && toCents(loyalty.data.balance) > 0 && (
          <label className="grid gap-1 rounded-2xl bg-white p-4 font-medium">
            {t('loyalty.pay', { balance: money(loyalty.data.balance) })}
            <input type="number" min={0} step="0.01" inputMode="decimal" value={points} onChange={(e) => setPoints(e.target.value)} className="field" />
            <span className="text-sm font-normal text-muted">{t('loyalty.payHint')}</span>
          </label>
        )}

        <section aria-label={t('cart.summary')} className="grid gap-1 rounded-2xl bg-white p-4">
          {quote.data && (
            <>
              <p className="flex justify-between"><span>{t('cart.subtotal')}</span><span className="tabular-nums">{money(quote.data.subtotal)}</span></p>
              {toCents(quote.data.discount) > 0 && <p className="flex justify-between"><span>{t('cart.discount')}</span><span className="tabular-nums">−{money(quote.data.discount)}</span></p>}
              {toCents(quote.data.pointsUsed) > 0 && <p className="flex justify-between"><span>{t('loyalty.used')}</span><span className="tabular-nums">−{money(quote.data.pointsUsed)}</span></p>}
              {type === 'DELIVERY' && <p className="flex justify-between"><span>{t('checkout.deliveryFee')}</span><span className="tabular-nums">{money(quote.data.deliveryFee)}</span></p>}
              <p className="flex justify-between text-lg font-semibold"><span>{t('cart.total')}</span><span data-testid="checkout-total" className="tabular-nums">{quote.isPlaceholderData ? '…' : money(quote.data.total)}</span></p>
            </>
          )}
          {quote.error && <p role="alert">{problemText(quote.error, t)}</p>}
          {[...quoteErrors.byLine].map(([i, message]) => (
            <p key={i} role="alert" className="text-sm font-semibold text-st-cancel-ink">{lines[i] ? `${l(lines[i].name)}: ` : ''}{message}</p>
          ))}
          {[...quoteErrors.byField].filter(([f]) => f !== 'scheduledAt').map(([f, message]) => (
            <p key={f} role="alert" className="text-sm font-semibold text-st-cancel-ink">{message}</p>
          ))}
          {blockingQuote && <Link to="/cart" className="font-semibold text-brand underline">{t('checkout.fixInCart')}</Link>}
        </section>

        {submit.error && (
          <div role="alert" className="rounded-2xl bg-st-cancel p-3 text-st-cancel-ink">
            {submitErrors && submitErrors.byLine.size > 0
              ? [...submitErrors.byLine].map(([i, message]) => <p key={i}>{lines[i] ? `${l(lines[i].name)}: ` : ''}{message}</p>)
              : <p>{problemText(submit.error, t)}</p>}
          </div>
        )}

        <div className="fixed inset-x-0 bottom-0 z-10 mx-auto max-w-3xl bg-cream/95 p-4 backdrop-blur">
          {!consent && <p className="mb-1 text-center text-sm text-muted">{t('consent.required')}</p>}
          <button type="submit" disabled={!canSubmit} className="btn btn-primary min-h-14 w-full text-lg">
            {submit.isPending
              ? t('checkout.sending')
              : !online
                ? t('cart.offline')
                : quote.data && !quote.isPlaceholderData
                  ? t(payment === 'ONLINE' ? 'checkout.pay' : 'checkout.place', { total: money(quote.data.total) })
                  : t('checkout.placeNoTotal')}
          </button>
        </div>
      </form>
    </main>
  )
}

function Radio({ name, checked, onChange, label }: { name: string; checked: boolean; onChange: () => void; label: string }) {
  return (
    <label className="flex min-h-11 cursor-pointer items-center gap-3">
      <input type="radio" name={name} checked={checked} onChange={onChange} className="h-5 w-5 accent-brand" />
      <span>{label}</span>
    </label>
  )
}
