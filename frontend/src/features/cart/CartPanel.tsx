import { Link } from 'react-router'
import { useTranslation } from 'react-i18next'
import { useLocalized } from '../../components/useLocalized'
import { cartTotalCents, useCart } from '../../stores/cart'
import { fromCents } from '../menu/money'

/** Корзина внизу экрана меню: состав и подсказка суммы, «Перейти в корзину» → `/cart` (quote и оформление, AT-12b). */
export function CartPanel() {
  const { t } = useTranslation()
  const l = useLocalized()
  const { lines, setQty } = useCart()
  if (lines.length === 0) return null

  return (
    <aside aria-label={t('cart.title')} className="fixed inset-x-0 bottom-0 z-10 mx-auto max-w-3xl rounded-t-2xl bg-white p-4 shadow-[0_-4px_16px_rgba(0,0,0,0.1)]">
      <h2 className="font-semibold">{t('cart.title')}</h2>
      <ul className="mt-2 max-h-40 overflow-y-auto">
        {lines.map((line) => (
          <li key={line.key} className="flex items-center justify-between gap-2 py-1">
            <span className="flex-1">
              {l(line.name)}
              {line.optionNames.length > 0 && (
                <span className="block text-sm text-muted">{line.optionNames.map((n) => l(n)).join(', ')}</span>
              )}
            </span>
            <span className="flex items-center gap-1">
              <button type="button" aria-label={`− ${l(line.name)}`} onClick={() => setQty(line.key, line.qty - 1)} className="h-8 w-8 rounded bg-cream">−</button>
              <span aria-live="polite" className="w-6 text-center">{line.qty}</span>
              <button type="button" aria-label={`+ ${l(line.name)}`} onClick={() => setQty(line.key, line.qty + 1)} className="h-8 w-8 rounded bg-cream">+</button>
            </span>
          </li>
        ))}
      </ul>
      <p className="mt-2 flex justify-between font-semibold">
        <span>{t('cart.total')}</span>
        <span data-testid="cart-total">{t('money', { value: fromCents(cartTotalCents(lines)) })}</span>
      </p>
      <p className="text-xs text-muted">{t('cart.note')}</p>
      <Link to="/cart" className="btn btn-primary mt-2 w-full">{t('cart.goToCart')}</Link>
    </aside>
  )
}
