import { Route, Routes, Link } from 'react-router'
import { useTranslation } from 'react-i18next'
import { HomePage } from './features/home/HomePage'
import { MenuPage } from './features/menu/MenuPage'
import { LangSwitch } from './components/LangSwitch'

export default function App() {
  const { t } = useTranslation()
  return (
    <div className="mx-auto min-h-dvh max-w-3xl">
      <header className="flex items-center justify-between bg-brand px-4 py-3 text-cream">
        <Link to="/" className="text-lg font-bold">{t('app.title')}</Link>
        <LangSwitch />
      </header>
      <Routes>
        <Route path="/" element={<HomePage />} />
        <Route path="/v/:slug" element={<MenuPage />} />
      </Routes>
    </div>
  )
}
