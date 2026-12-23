import { Outlet, Route, Routes, Link } from 'react-router'
import { useTranslation } from 'react-i18next'
import { HomePage } from './features/home/HomePage'
import { MenuPage } from './features/menu/MenuPage'
import { LangSwitch } from './components/LangSwitch'
import { RequireRole } from './auth/RequireRole'
import { useClearOnLogout } from './auth/useClearOnLogout'
import { StaffLoginPage } from './features/staff/StaffLoginPage'
import { KitchenPage } from './features/kitchen/KitchenPage'
import { WaiterPage } from './features/waiter/WaiterPage'
import { CashierPage } from './features/cashier/CashierPage'
import { AdminPage } from './features/admin/AdminPage'
import { BoardPage } from './features/board/BoardPage'

/** Гостевые экраны: узкая колонка и шапка бренда. Экраны персонала — на всю ширину, со своей шапкой. */
function GuestLayout() {
  const { t } = useTranslation()
  return (
    <div className="mx-auto min-h-dvh max-w-3xl">
      <header className="flex items-center justify-between bg-brand px-4 py-3 text-cream">
        <Link to="/" className="text-lg font-bold">{t('app.title')}</Link>
        <LangSwitch />
      </header>
      <Outlet />
    </div>
  )
}

export default function App() {
  useClearOnLogout()
  return (
    <Routes>
      <Route element={<GuestLayout />}>
        <Route path="/" element={<HomePage />} />
        <Route path="/v/:slug" element={<MenuPage />} />
      </Route>
      <Route path="/staff/login" element={<StaffLoginPage />} />
      <Route path="/kitchen" element={<RequireRole roles={['COOK', 'VENUE_MANAGER']}><KitchenPage /></RequireRole>} />
      <Route path="/waiter" element={<RequireRole roles={['WAITER']}><WaiterPage /></RequireRole>} />
      <Route path="/cashier" element={<RequireRole roles={['CASHIER']}><CashierPage /></RequireRole>} />
      <Route path="/admin/*" element={<RequireRole roles={['ADMIN']}><AdminPage /></RequireRole>} />
      <Route path="/board" element={<BoardPage />} />
    </Routes>
  )
}
