import { Link, Outlet } from 'react-router'
import { useTranslation } from 'react-i18next'
import { LangSwitch } from '../../components/LangSwitch'
import { TableBadge } from './TableBadge'

/** Гостевые экраны: узкая колонка, шапка бренда, плашка стола из QR. Экраны персонала — на всю ширину, со своей шапкой. */
export function GuestLayout() {
  const { t } = useTranslation()
  return (
    <div className="mx-auto min-h-dvh max-w-3xl">
      <header className="flex items-center justify-between bg-brand px-4 py-3 text-cream">
        <Link to="/" className="text-lg font-bold">{t('app.title')}</Link>
        <LangSwitch />
      </header>
      <TableBadge />
      <Outlet />
    </div>
  )
}
