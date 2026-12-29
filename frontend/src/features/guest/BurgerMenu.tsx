import { useQuery } from '@tanstack/react-query'
import { NavLink } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type Schemas } from '../../api/client'
import { Dialog } from '../../components/Dialog'
import { useLocalized } from '../../components/useLocalized'
import { setLang, type Lang } from '../../i18n'
import { useAuth } from '../../stores/auth'
import { useCurrentTable } from '../../stores/table'
import { VenueHoursText } from '../home/HomePage'

const item = ({ isActive }: { isActive: boolean }) =>
  `flex min-h-12 items-center justify-between gap-2 rounded-xl px-3 font-semibold ${isActive ? 'bg-brand text-cream' : 'text-ink hover:bg-cream'}`

/** Бургер-меню (дизайн V2-Burger): главная, точки с часами, корзина, бронь стола, мои заказы, вход, язык. Esc и тап по фону закрывают. */
export function BurgerMenu({ onClose }: { onClose: () => void }) {
  const { t, i18n } = useTranslation()
  const l = useLocalized()
  const loggedIn = useAuth((s) => !!s.accessToken)
  const atTable = useCurrentTable() !== null
  const venues = useQuery({ queryKey: ['venues'], queryFn: () => api<Schemas['Venue'][]>('core', '/api/venues') })
  const langs: { code: Lang; label: string }[] = [{ code: 'kg', label: 'Кыргызча' }, { code: 'ru', label: 'Русский' }]

  return (
    <Dialog title={t('nav.menu')} onClose={onClose} side>
      <nav aria-label={t('nav.menu')} className="grid gap-1">
        <NavLink to="/" end onClick={onClose} className={item}>{t('nav.home')}</NavLink>
        {venues.data?.map((v) => (
          <NavLink key={v.id} to={`/v/${v.slug}`} onClick={onClose} className={item}>
            <span>{l(v.name)}</span>
            <span className="text-xs font-medium opacity-80"><VenueHoursText venue={v} /></span>
          </NavLink>
        ))}
        {!atTable && <NavLink to="/cart" onClick={onClose} className={item}>{t('cart.title')}</NavLink>}
        <NavLink to="/booking" onClick={onClose} className={item}>{t('booking.title')}</NavLink>
        <NavLink to="/me" onClick={onClose} className={item}>{t('nav.myOrders')}</NavLink>
        {!loggedIn && <NavLink to="/login" onClick={onClose} className={item}>{t('nav.login')}</NavLink>}
        <NavLink to="/privacy" onClick={onClose} className={item}>{t('nav.privacy')}</NavLink>
      </nav>
      <div role="group" aria-label={t('nav.language')} className="mt-6 grid grid-cols-2 gap-2">
        {langs.map(({ code, label }) => (
          <button key={code} type="button" aria-pressed={i18n.language === code} onClick={() => setLang(code)} className={`btn ${i18n.language === code ? 'btn-primary' : 'btn-secondary'}`}>
            {label}
          </button>
        ))}
      </div>
    </Dialog>
  )
}
