import { Link } from 'react-router'
import { useTranslation } from 'react-i18next'
import { Icon } from '../../components/Icon'
import { cartTotalCents, useCart } from '../../stores/cart'
import { fromCents } from '../menu/money'

/** Полоса корзины внизу экрана меню (на компьютере вместо неё CartSide): сколько позиций и сумма, тап → `/cart` (состав, quote и оформление, AT-12b). Не закрывает меню. */
export function CartPanel() {
  const { t } = useTranslation()
  const lines = useCart((s) => s.lines)
  if (lines.length === 0) return null
  const count = lines.reduce((sum, l) => sum + l.qty, 0)

  return (
    <aside aria-label={t('cart.title')} className="anim-fade fixed inset-x-0 bottom-0 z-10 mx-auto max-w-3xl px-4 lg:hidden pb-[max(1rem,env(safe-area-inset-bottom))]">
      <Link to="/cart" className="btn btn-primary w-full justify-between gap-3 px-4 shadow-lg shadow-ink/20">
        <span className="flex items-center gap-2">
          <span className="min-w-7 rounded-full bg-cream/20 px-2 text-sm tabular-nums">{count}</span>
          {t('cart.goToCart')}
        </span>
        <span className="flex items-center gap-1 tabular-nums">
          <span data-testid="cart-total">{t('money', { value: fromCents(cartTotalCents(lines)) })}</span>
          <Icon name="chevron" />
        </span>
      </Link>
    </aside>
  )
}
