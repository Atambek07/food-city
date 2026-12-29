import { Link } from 'react-router'
import { useTranslation } from 'react-i18next'
import { useLocalized } from '../../components/useLocalized'
import { cartTotalCents, useCart } from '../../stores/cart'
import { fromCents } from '../menu/money'

/**
 * Корзина сбоку от меню на компьютере (lg+): состав и количество видны, пока гость листает меню.
 * Итог и проверку позиций по-прежнему делает `/cart` (quote сервера); здесь — сумма по ценам меню.
 */
export function CartSide({ className = '' }: { className?: string }) {
  const { t } = useTranslation()
  const l = useLocalized()
  const { lines, setQty } = useCart()

  return (
    <aside aria-label={t('cart.title')} className={`sticky top-20 max-h-[calc(100dvh-6rem)] self-start overflow-y-auto rounded-2xl bg-white p-4 ${className}`}>
      <h2 className="text-lg font-semibold">{t('cart.title')}</h2>
      {lines.length === 0 ? (
        <p className="mt-2 text-sm text-muted">{t('cart.sideEmpty')}</p>
      ) : (
        <>
          <ul className="mt-2 divide-y divide-cream">
            {lines.map((line) => (
              <li key={line.key} className="py-2">
                <p className="font-medium">{l(line.name)}</p>
                {line.optionNames.length > 0 && <p className="text-sm text-muted">{line.optionNames.map((n) => l(n)).join(', ')}</p>}
                <div className="mt-1 flex items-center justify-between">
                  <span className="flex items-center">
                    <button type="button" aria-label={t('cart.less', { name: l(line.name) })} onClick={() => setQty(line.key, line.qty - 1)} className="btn btn-secondary w-11 px-0">−</button>
                    <span className="w-8 text-center tabular-nums" aria-label={t('cart.qty', { count: line.qty })}>{line.qty}</span>
                    <button type="button" aria-label={t('cart.more', { name: l(line.name) })} onClick={() => setQty(line.key, line.qty + 1)} className="btn btn-secondary w-11 px-0">+</button>
                  </span>
                  <span className="font-semibold tabular-nums">{t('money', { value: fromCents(line.unitCents * line.qty) })}</span>
                </div>
              </li>
            ))}
          </ul>
          <p className="mt-2 flex justify-between border-t border-cream pt-3 font-semibold">
            <span>{t('cart.subtotal')}</span>
            <span className="tabular-nums">{t('money', { value: fromCents(cartTotalCents(lines)) })}</span>
          </p>
          <Link to="/cart" className="btn btn-primary mt-3 w-full">{t('cart.goToCart')}</Link>
        </>
      )}
    </aside>
  )
}
