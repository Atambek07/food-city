import { useEffect, useState } from 'react'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useNavigate, Navigate } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, ApiError, type OrderSchemas, type Schemas } from '../../api/client'
import { problemText } from '../../api/problem'
import { decodeJwt } from '../../auth/jwt'
import { isFullPhone, PhoneField } from '../../components/PhoneField'
import { useLocalized } from '../../components/useLocalized'
import { useMoney } from '../../components/useMoney'
import { useOnline } from '../../components/useOnline'
import { useAuth } from '../../stores/auth'
import { useCart } from '../../stores/cart'
import { saveCartBackup } from '../../stores/cartBackup'
import { useCheckoutDraft, type DraftAddress } from '../../stores/checkoutDraft'
import { useMyOrders } from '../../stores/myOrders'
import { useCurrentTable } from '../../stores/table'
import { cartItems, splitErrors } from '../cart/quote'
import { attemptKey, finishAttempt } from './attempt'

type SavedAddress = OrderSchemas['SavedAddress']

/** Адрес для заказа и quote: без улицы — null, пустые поля — null. */
function toDelivery(a: DraftAddress) {
  return a.address.trim()
    ? {
        address: a.address.trim(),
        entrance: a.entrance.trim() || null,
        floor: a.floor.trim() || null,
        apartment: a.apartment.trim() || null,
        landmark: a.landmark.trim() || null,
      }
    : null
}

/** Сохранённый адрес → поля формы. */
function fromSaved(a: SavedAddress): DraftAddress {
  return { address: a.address, entrance: a.entrance ?? '', floor: a.floor ?? '', apartment: a.apartment ?? '', landmark: a.landmark ?? '' }
}

/**
 * Оформление доставки с телефона клиента.
 * Итог и доставку считает сервер (quote), заказ — `POST /api/orders` с Idempotency-Key.
 */
export function CheckoutPage() {
  return useCurrentTable() ? <Navigate to="/" replace /> : <DeliveryForm />
}

function DeliveryForm() {
  const { t, i18n } = useTranslation()
  const l = useLocalized()
  const money = useMoney()
  const online = useOnline()
  const navigate = useNavigate()
  const { lines, clear } = useCart()
  const queryClient = useQueryClient()
  const loggedIn = useAuth((s) => !!s.accessToken)
  const customer = useAuth((s) => decodeJwt(s.accessToken)?.role === 'CUSTOMER')
  const addOrder = useMyOrders((s) => s.add)
  // адрес, контакты и оплата — в черновике (localStorage): уход в меню и обратно их не стирает
  const { address, contact, payment, setAddress: setAddr, setContact: set, setPayment } = useCheckoutDraft()
  const [consent, setConsent] = useState(false)
  const me = useQuery({ queryKey: ['me'], queryFn: () => api<Schemas['User']>('core', '/api/me'), enabled: loggedIn })
  useEffect(() => {
    if (!me.data) return
    const c = useCheckoutDraft.getState().contact
    set({ name: c.name || me.data.name, phone: isFullPhone(c.phone) ? c.phone : me.data.phone })
  }, [me.data, set])
  const saved = useQuery({ queryKey: ['me', 'addresses'], queryFn: () => api<SavedAddress[]>('order', '/api/me/addresses'), enabled: customer })
  const removeSaved = useMutation({
    mutationFn: (id: number) => api<void>('order', `/api/me/addresses/${id}`, { method: 'DELETE' }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['me', 'addresses'] }),
  })

  const delivery = toDelivery(address)
  // quote доставки — по полному адресу: через 600 мс после ввода или сразу при уходе из поля, а не на каждую букву
  const [quotedDelivery, setQuotedDelivery] = useState(delivery)
  const deliveryJson = JSON.stringify(delivery)
  useEffect(() => {
    const timer = setTimeout(() => setQuotedDelivery(JSON.parse(deliveryJson) as typeof delivery), 600)
    return () => clearTimeout(timer)
  }, [deliveryJson])
  const commitAddress = () => setQuotedDelivery(delivery)
  const pickSaved = (a: SavedAddress) => {
    setAddr(fromSaved(a))
    setQuotedDelivery(toDelivery(fromSaved(a)))
  }
  // как в приложениях доставки: пустая форма сама берёт последний адрес
  useEffect(() => {
    const first = saved.data?.[0]
    if (first && !useCheckoutDraft.getState().address.address.trim()) {
      setAddr(fromSaved(first))
      setQuotedDelivery(toDelivery(fromSaved(first)))
    }
  }, [saved.data, setAddr])
  const orderBody: OrderSchemas['QuoteRequest'] = {
    type: 'DELIVERY',
    serveToTable: false,
    delivery,
    items: cartItems(lines),
  }
  const quoteBody = { ...orderBody, delivery: quotedDelivery }
  const ready = lines.length > 0 && !!quotedDelivery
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
      // адрес в «Мои адреса» записал сервер вместе с заказом — список устарел
      void queryClient.invalidateQueries({ queryKey: ['me', 'addresses'] })
      // адрес и контакты остаются для следующего заказа, комментарий — только к этому
      set({ comment: '' })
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
  const addressQuoted = deliveryJson === JSON.stringify(quotedDelivery)
  const canSubmit = consent && ready && addressQuoted && online && !submit.isPending && !!quote.data && !quote.isPlaceholderData && !blockingQuote

  return (
    <main className="p-4 pb-36">
      <div className="flex items-center gap-2">
        <Link to="/cart" aria-label={t('checkout.backToCart')} className="flex h-11 w-11 items-center justify-center rounded-full text-xl"><span aria-hidden="true">←</span></Link>
        <h1 className="text-2xl font-semibold">{t('checkout.title')}</h1>
      </div>

      {/* состав перед оплатой: гостю не нужно помнить корзину, чтобы проверить заказ */}
      <details className="mt-3 rounded-2xl bg-white p-4">
        <summary className="flex min-h-11 cursor-pointer items-center justify-between font-semibold">
          <span>{t('checkout.items', { count: lines.reduce((n, x) => n + x.qty, 0) })}</span>
          <span className="text-sm text-brand">{t('checkout.showItems')}</span>
        </summary>
        <ul className="mt-2 grid gap-1 text-sm">
          {lines.map((x) => <li key={x.key} className="flex justify-between gap-3"><span>{l(x.name)}</span><span className="shrink-0 tabular-nums text-muted">×{x.qty}</span></li>)}
        </ul>
      </details>

      <form
        onSubmit={(e) => {
          e.preventDefault()
          if (canSubmit) submit.mutate()
        }}
        className="mt-3 grid gap-4"
      >
        <fieldset className="grid gap-3 rounded-2xl bg-white p-4">
          <legend className="float-left font-semibold">{t('checkout.address')}</legend>
          {!!saved.data?.length && (
            <ul aria-label={t('checkout.savedAddresses')} className="clear-both -mx-4 flex gap-2 overflow-x-auto px-4 [scrollbar-width:none]">
              {saved.data.map((a) => {
                const label = [a.address, a.apartment && `${t('checkout.apartment')} ${a.apartment}`].filter(Boolean).join(', ')
                const active = JSON.stringify(toDelivery(fromSaved(a))) === deliveryJson
                return (
                  <li key={a.id} className={`flex shrink-0 items-center rounded-full border ${active ? 'border-brand bg-brand/10' : 'border-muted/30 bg-cream'}`}>
                    <button type="button" aria-pressed={active} onClick={() => pickSaved(a)} className="min-h-11 max-w-56 truncate pl-4 pr-1 text-sm font-medium">{label}</button>
                    <button type="button" aria-label={t('checkout.deleteAddress', { address: label })} onClick={() => removeSaved.mutate(a.id)} disabled={removeSaved.isPending} className="flex h-11 w-10 items-center justify-center text-muted"><span aria-hidden="true">×</span></button>
                  </li>
                )
              })}
            </ul>
          )}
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
        </fieldset>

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
          <Radio name="payment" checked={payment === 'CASH'} onChange={() => setPayment('CASH')} label={t('checkout.payCash')} />
        </fieldset>

        <div className="grid gap-2 rounded-2xl bg-white p-4">
          <label className="flex min-h-11 items-start gap-3 font-medium">
            <input type="checkbox" checked={consent} onChange={(e) => setConsent(e.target.checked)} required className="mt-1 h-6 w-6 shrink-0 accent-brand" />
            <span>{t('consent.label')}</span>
          </label>
          <Link to="/privacy" className="ml-9 inline-flex min-h-11 items-center font-semibold text-brand underline">{t('consent.policy')}</Link>
        </div>

        {/* до расчёта суммы карточка была пустой белой плашкой */}
        {(quote.data || quote.error || quoteErrors.byLine.size > 0 || quoteErrors.byField.size > 0) && (
        <section aria-label={t('cart.summary')} className="grid gap-1 rounded-2xl bg-white p-4">
          {quote.data && (
            <>
              <p className="flex justify-between"><span>{t('cart.subtotal')}</span><span className="tabular-nums">{money(quote.data.subtotal)}</span></p>
              <p className="flex justify-between"><span>{t('checkout.deliveryFee')}</span><span className="tabular-nums">{money(quote.data.deliveryFee)}</span></p>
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
        )}

        {submit.error && (
          <div role="alert" className="rounded-2xl bg-st-cancel p-3 text-st-cancel-ink">
            {submitErrors && submitErrors.byLine.size > 0
              ? [...submitErrors.byLine].map(([i, message]) => <p key={i}>{lines[i] ? `${l(lines[i].name)}: ` : ''}{message}</p>)
              : <p>{problemText(submit.error, t)}</p>}
          </div>
        )}

        <div className="fixed inset-x-0 bottom-0 z-10 mx-auto max-w-3xl bg-cream/95 p-4 backdrop-blur">
          {/* почему кнопка неактивна — первая невыполненная причина, по порядку формы */}
          {online && !submit.isPending && (!quotedDelivery || !consent) && (
            <p className="mb-1 text-center text-sm text-muted">{t(!quotedDelivery ? 'checkout.addressFirst' : 'consent.required')}</p>
          )}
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
