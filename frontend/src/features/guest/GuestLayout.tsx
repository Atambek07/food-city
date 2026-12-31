import { useState } from 'react'
import { Link, Outlet, useMatch } from 'react-router'
import { useTranslation } from 'react-i18next'
import { setLang } from '../../i18n'
import { useOnline } from '../../components/useOnline'
import { useCart } from '../../stores/cart'
import { useCurrentTable } from '../../stores/table'
import { BurgerMenu } from './BurgerMenu'
import { TableBadge } from './TableBadge'
import { UserNotifications } from './UserNotifications'

/**
 * Гостевые экраны (дизайн V2-Home, I01-Navigation): шапка ☰ · FOOD CITY · язык · корзина, плашка стола из QR,
 * офлайн-баннер (V2-Offline). Экраны персонала — на всю ширину, со своей шапкой.
 */
export function GuestLayout() {
  const { t, i18n } = useTranslation()
  const [menuOpen, setMenuOpen] = useState(false)
  const count = useCart((s) => s.lines.reduce((sum, l) => sum + l.qty, 0))
  const atTable = useCurrentTable() !== null
  const online = useOnline()
  const other = i18n.language === 'kg' ? 'ru' : 'kg'
  // меню на компьютере — шире (две колонки блюд + корзина сбоку); остальные экраны гостя — узкой колонкой
  const width = useMatch('/v/:slug') ? 'max-w-3xl lg:max-w-6xl' : 'max-w-3xl'

  return (
    <div className="min-h-dvh">
      {/* шапка на всю ширину, содержимое — колонкой: на ноутбуке персиковая полоса не висит обрывком посреди крема */}
      <header className="sticky top-0 z-20 bg-peach/90 backdrop-blur">
        <div className={`mx-auto flex h-14 items-center gap-1 px-2 ${width}`}>
        <button type="button" onClick={() => setMenuOpen(true)} aria-label={t('nav.openMenu')} aria-expanded={menuOpen} className="flex h-11 w-11 items-center justify-center rounded-full">
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true"><path d="M4 7h16M4 12h16M4 17h10" /></svg>
        </button>
        <Link to="/" className="border-[1.5px] border-brand px-2 py-0.5 text-sm font-semibold tracking-[0.1em] text-brand">FOOD CITY</Link>
        <button type="button" onClick={() => setLang(other)} aria-label={t('nav.switchLang', { code: other.toUpperCase() })} className="ml-auto min-h-11 min-w-11 rounded-full px-2 text-sm font-semibold text-brand">
          <span aria-hidden="true" className="rounded-full border-[1.5px] border-brand px-2.5 py-1">{other.toUpperCase()}</span>
        </button>
        {/* за столом заказ принимает официант — корзины нет (решение 29.12) */}
        {!atTable && (
          <Link to="/cart" aria-label={t('nav.cart', { count })} className="relative flex h-11 w-11 items-center justify-center rounded-full">
            <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true"><path d="M5 8h14l-1.4 11H6.4z" /><path d="M9 8a3 3 0 0 1 6 0" /></svg>
            {count > 0 && <span aria-hidden="true" className="absolute right-0.5 top-1 min-w-[18px] rounded-full bg-brand px-1 text-center text-[11px] font-semibold leading-[18px] text-white">{count}</span>}
          </Link>
        )}
        </div>
      </header>
      <div className={`mx-auto ${width}`}>
      {!online && (
        <p role="status" className="bg-st-cooking px-4 py-2 text-sm font-semibold text-st-cooking-ink">{t('nav.offline')}</p>
      )}
      <UserNotifications />
      <TableBadge />
      <Outlet />
      </div>
      {menuOpen && <BurgerMenu onClose={() => setMenuOpen(false)} />}
    </div>
  )
}
