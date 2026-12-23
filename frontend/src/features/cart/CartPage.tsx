import { useEffect, useState } from 'react'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Link } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas, type Schemas } from '../../api/client'
import { problemText } from '../../api/problem'
import { useLocalized } from '../../components/useLocalized'
import { useMoney } from '../../components/useMoney'
import { useOnline } from '../../components/useOnline'
import { useCart, type CartLine } from '../../stores/cart'
import { useCurrentTable } from '../../stores/table'
import { fromCents, toCents } from '../menu/money'
import { cartItems, splitErrors } from './quote'

/**
 * Корзина `/cart` (дизайн V2-Cart): группы по точкам, итог и ошибки по позициям считает сервер
 * (`POST /api/orders/quote`), промокод, удаление с «Вернуть» 5 с.
 */
export function CartPage() {
  const { t } = useTranslation()
  const l = useLocalized()
  const money = useMoney()
  const online = useOnline()
  const { lines, setQty } = useCart()
  const table = useCurrentTable()
  const [promoInput, setPromoInput] = useState('')
  const [promo, setPromo] = useState('')
  const [removed, setRemoved] = useState<{ line: CartLine; index: number } | null>(null)

  useEffect(() => {
    if (!removed) return
    const timer = setTimeout(() => setRemoved(null), 5000)
    return () => clearTimeout(timer)
  }, [removed])

  const venues = useQuery({ queryKey: ['venues'], queryFn: () => api<Schemas['Venue'][]>('core', '/api/venues') })
  const body: OrderSchemas['QuoteRequest'] = {
    type: table ? 'DINE_IN' : 'PICKUP',
    serveToTable: true,
    ...(table ? { tableQrToken: table.qrToken } : {}),
    items: cartItems(lines),
    promoCode: promo || null,
  }
  const quote = useQuery({
    queryKey: ['quote', body],
    queryFn: () => api<OrderSchemas['Quote']>('order', '/api/orders/quote', { method: 'POST', body: JSON.stringify(body) }),
    enabled: lines.length > 0,
    placeholderData: keepPreviousData,
  })
  const { byLine, byField } = splitErrors(quote.data?.errors)
  const fresh = quote.data && !quote.isPlaceholderData

  if (lines.length === 0 && !removed) {
    return (
      <main className="flex flex-col items-center gap-4 p-8 text-center">
        <h1 className="text-2xl font-extrabold">{t('cart.empty')}</h1>
        <Link to="/" className="btn btn-primary">{t('cart.toMenu')}</Link>
      </main>
    )
  }

  const remove = (line: CartLine) => {
    setRemoved({ line, index: lines.indexOf(line) })
    setQty(line.key, 0)
  }
  const undo = () => {
    if (!removed) return
    useCart.setState((s) => ({ lines: [...s.lines.slice(0, removed.index), removed.line, ...s.lines.slice(removed.index)] }))
    setRemoved(null)
  }
  const slugs = [...new Set(lines.map((line) => line.venueSlug))]
  const venueName = (slug: string) => {
    const v = venues.data?.find((x) => x.slug === slug)
    return v ? l(v.name) : slug
  }
  // Сервер пересчитал цену: позицию узнаём по блюду, если оно в корзине одной строкой
  const serverItem = (line: CartLine) => {
    if (lines.filter((x) => x.dishId === line.dishId).length !== 1) return undefined
    return quote.data?.venues.flatMap((v) => v.items).find((i) => i.dishId === line.dishId)
  }
  const blocked = !fresh || byLine.size > 0 || byField.size > 0 || !online

  return (
    <main className="p-4 pb-32">
      <h1 className="text-2xl font-extrabold">{t('cart.title')}</h1>

      {slugs.map((slug) => (
        <section key={slug} aria-label={venueName(slug)} className="mt-4 rounded-3xl bg-white p-4">
          <h2 className="mb-2 w-max rounded-md bg-brand px-2 py-0.5 text-xs font-extrabold uppercase tracking-wider text-cream">{venueName(slug)}</h2>
          <ul className="divide-y divide-cream">
            {lines.map((line, index) => {
              if (line.venueSlug !== slug) return null
              const server = serverItem(line)
              const changed = server && toCents(server.unitPrice) !== line.unitCents
              return (
                <li key={line.key} className="py-2">
                  <div className="flex items-center gap-2">
                    <span className="min-w-0 flex-1">
                      <span className="font-semibold">{l(line.name)}</span>
                      {line.optionNames.length > 0 && <span className="block text-sm text-muted">{line.optionNames.map((n) => l(n)).join(', ')}</span>}
                    </span>
                    <span className="flex items-center">
                      <button type="button" aria-label={t('cart.less', { name: l(line.name) })} onClick={() => (line.qty === 1 ? remove(line) : setQty(line.key, line.qty - 1))} className="btn btn-secondary w-11 px-0">−</button>
                      <span className="w-7 text-center tabular-nums" aria-label={t('cart.qty', { count: line.qty })}>{line.qty}</span>
                      <button type="button" aria-label={t('cart.more', { name: l(line.name) })} onClick={() => setQty(line.key, line.qty + 1)} className="btn btn-secondary w-11 px-0">+</button>
                    </span>
                    <span className="w-20 text-right font-semibold tabular-nums">
                      {server ? money(server.lineTotal) : t('money', { value: fromCents(line.unitCents * line.qty) })}
                    </span>
                  </div>
                  {changed && <p className="mt-1 text-sm text-st-cooking-ink">{t('cart.priceChanged', { was: t('money', { value: fromCents(line.unitCents) }), now: money(server.unitPrice) })}</p>}
                  {byLine.has(index) && <p role="alert" className="mt-1 text-sm font-semibold text-st-cancel-ink">{byLine.get(index)}</p>}
                </li>
              )
            })}
          </ul>
        </section>
      ))}

      <form
        className="mt-4 flex gap-2"
        onSubmit={(e) => {
          e.preventDefault()
          setPromo(promoInput.trim())
        }}
      >
        <label className="flex-1">
          <span className="sr-only">{t('cart.promo')}</span>
          <input value={promoInput} onChange={(e) => setPromoInput(e.target.value)} placeholder={t('cart.promo')} maxLength={50} className="field" />
        </label>
        <button type="submit" className="btn btn-secondary">{t('cart.apply')}</button>
      </form>
      {byField.has('promoCode') && <p role="alert" className="mt-1 text-sm font-semibold text-st-cancel-ink">{byField.get('promoCode')}</p>}

      <section aria-label={t('cart.summary')} aria-busy={quote.isFetching} className="mt-4 grid gap-1 rounded-3xl bg-white p-4">
        {quote.data && (
          <>
            <p className="flex justify-between"><span>{t('cart.subtotal')}</span><span className="tabular-nums">{money(quote.data.subtotal)}</span></p>
            {toCents(quote.data.discount) > 0 && <p className="flex justify-between"><span>{t('cart.discount')}</span><span className="tabular-nums">−{money(quote.data.discount)}</span></p>}
            <p className="flex justify-between text-lg font-extrabold"><span>{t('cart.total')}</span><span data-testid="cart-total" className="tabular-nums">{fresh ? money(quote.data.total) : '…'}</span></p>
            <p className="text-xs text-muted">{t('cart.serverNote')}</p>
          </>
        )}
        {quote.isLoading && <p role="status" className="text-muted">{t('cart.counting')}</p>}
        {quote.error && (
          <div role="alert">
            <p>{problemText(quote.error, t)}</p>
            <button type="button" onClick={() => void quote.refetch()} className="btn btn-secondary mt-2">{t('app.retry')}</button>
          </div>
        )}
        {[...byField].filter(([field]) => field !== 'promoCode').map(([field, message]) => (
          <p key={field} role="alert" className="text-sm font-semibold text-st-cancel-ink">{message}</p>
        ))}
      </section>

      {removed && (
        <div role="status" className="fixed inset-x-4 bottom-24 z-10 mx-auto flex max-w-md items-center justify-between rounded-2xl bg-ink px-4 py-2 text-cream">
          <span>{t('cart.removed', { name: l(removed.line.name) })}</span>
          <button type="button" onClick={undo} className="btn font-bold text-peach">{t('cart.undo')}</button>
        </div>
      )}

      {lines.length > 0 && (
        <div className="fixed inset-x-0 bottom-0 z-10 mx-auto max-w-3xl bg-cream/95 p-4 backdrop-blur">
          {blocked ? (
            <button type="button" disabled className="btn btn-primary min-h-14 w-full text-lg">{online ? t('cart.checkout') : t('cart.offline')}</button>
          ) : (
            <Link to={promo ? `/checkout?promo=${encodeURIComponent(promo)}` : '/checkout'} className="btn btn-primary min-h-14 w-full text-lg">
              {t('cart.checkoutTotal', { total: money(quote.data!.total) })}
            </Link>
          )}
        </div>
      )}
    </main>
  )
}
