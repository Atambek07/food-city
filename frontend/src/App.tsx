import { lazy, Suspense, type ComponentType } from 'react'
import { Route, Routes } from 'react-router'
import { HomePage } from './features/home/HomePage'
import { MenuPage } from './features/menu/MenuPage'
import { GuestLayout } from './features/guest/GuestLayout'
import { TablePage } from './features/table/TablePage'
import { CartPage } from './features/cart/CartPage'
import { RequireRole } from './auth/RequireRole'
import { useClearOnLogout } from './auth/useClearOnLogout'

// Гость с телефона открывает главную, меню, стол и корзину — они в основном файле.
// Остальное (персонал, админка, оплата, бронь…) грузится отдельным файлом, когда его откроют.
function page<K extends string>(load: () => Promise<Record<K, ComponentType>>, name: K) {
  return lazy(() => load().then(m => ({ default: m[name] })))
}

const TabletPage = page(() => import('./features/tablet/TabletPage'), 'TabletPage')
const CheckoutPage = page(() => import('./features/checkout/CheckoutPage'), 'CheckoutPage')
const PayPage = page(() => import('./features/pay/PayPage'), 'PayPage')
const BankPage = page(() => import('./features/bank/BankPage'), 'BankPage')
const StatusPage = page(() => import('./features/status/StatusPage'), 'StatusPage')
const LoginPage = page(() => import('./features/account/LoginPage'), 'LoginPage')
const RegisterPage = page(() => import('./features/account/RegisterPage'), 'RegisterPage')
const MePage = page(() => import('./features/account/MePage'), 'MePage')
const PrivacyPage = page(() => import('./features/privacy/PrivacyPage'), 'PrivacyPage')
const StaffLoginPage = page(() => import('./features/staff/StaffLoginPage'), 'StaffLoginPage')
const KitchenPage = page(() => import('./features/kitchen/KitchenPage'), 'KitchenPage')
const ManageCooksPage = page(() => import('./features/manage/ManageCooksPage'), 'ManageCooksPage')
const ManageHoursPage = page(() => import('./features/manage/ManageHoursPage'), 'ManageHoursPage')
const ManageMenuPage = page(() => import('./features/manage/ManageMenuPage'), 'ManageMenuPage')
const StopListPage = page(() => import('./features/manage/StopListPage'), 'StopListPage')
const ManageReportPage = page(() => import('./features/manage/ManageReportPage'), 'ManageReportPage')
const ManageOrdersPage = page(() => import('./features/manage/ManageOrdersPage'), 'ManageOrdersPage')
const ManageReviewsPage = lazy(async () => {
  const [{ ManageReviewsPage: Reviews }, { ManagerTabs }] = await Promise.all([
    import('./features/reviews/Reviews'), import('./features/manage/ManageCooksPage')])
  return { default: () => <Reviews tabs={<ManagerTabs />} /> }
})
const WaiterPage = page(() => import('./features/waiter/WaiterPage'), 'WaiterPage')
const CashierPage = page(() => import('./features/cashier/CashierPage'), 'CashierPage')
const AdminPage = page(() => import('./features/admin/AdminPage'), 'AdminPage')
const FloorPage = page(() => import('./features/floor/FloorPage'), 'FloorPage')
const BoardPage = page(() => import('./features/board/BoardPage'), 'BoardPage')
const BookingPage = page(() => import('./features/booking/BookingPage'), 'BookingPage')
const ReservationPage = page(() => import('./features/booking/ReservationPage'), 'ReservationPage')
const CashierBookingsPage = page(() => import('./features/cashier/CashierBookingsPage'), 'CashierBookingsPage')
const CashierDeliveryPage = page(() => import('./features/cashier/CashierDeliveryPage'), 'CashierDeliveryPage')

export default function App() {
  useClearOnLogout()
  return (
    <Suspense fallback={null}>
    <Routes>
      <Route path="/tablet" element={<TabletPage />} />
      <Route element={<GuestLayout />}>
        <Route path="/" element={<HomePage />} />
        <Route path="/v/:slug" element={<MenuPage />} />
        <Route path="/t/:tableToken" element={<TablePage />} />
        <Route path="/cart" element={<CartPage />} />
        <Route path="/checkout" element={<CheckoutPage />} />
        <Route path="/pay/:paymentId" element={<PayPage />} />
        <Route path="/o/:token" element={<StatusPage />} />
        <Route path="/booking" element={<BookingPage />} />
        <Route path="/b/:token" element={<ReservationPage />} />
        <Route path="/login" element={<LoginPage />} />
        <Route path="/register" element={<RegisterPage />} />
        <Route path="/me" element={<MePage />} />
        <Route path="/privacy" element={<PrivacyPage />} />
      </Route>
      <Route path="/bank/pay/:id" element={<BankPage />} />
      <Route path="/staff/login" element={<StaffLoginPage />} />
      <Route path="/kitchen" element={<RequireRole roles={['COOK', 'VENUE_MANAGER']}><KitchenPage /></RequireRole>} />
      <Route path="/manage/cooks" element={<RequireRole roles={['VENUE_MANAGER']}><ManageCooksPage /></RequireRole>} />
      <Route path="/manage/menu/*" element={<RequireRole roles={['VENUE_MANAGER']}><ManageMenuPage /></RequireRole>} />
      <Route path="/manage/hours" element={<RequireRole roles={['VENUE_MANAGER']}><ManageHoursPage /></RequireRole>} />
      <Route path="/stop-list" element={<RequireRole roles={['COOK', 'VENUE_MANAGER']}><StopListPage /></RequireRole>} />
      <Route path="/manage/report" element={<RequireRole roles={['VENUE_MANAGER']}><ManageReportPage /></RequireRole>} />
      <Route path="/manage/orders" element={<RequireRole roles={['VENUE_MANAGER']}><ManageOrdersPage /></RequireRole>} />
      <Route path="/manage/reviews" element={<RequireRole roles={['VENUE_MANAGER']}><ManageReviewsPage /></RequireRole>} />
      <Route path="/waiter" element={<RequireRole roles={['WAITER']}><WaiterPage /></RequireRole>} />
      <Route path="/cashier" element={<RequireRole roles={['CASHIER']}><CashierPage /></RequireRole>} />
      <Route path="/cashier/delivery" element={<RequireRole roles={['CASHIER']}><CashierDeliveryPage /></RequireRole>} />
      <Route path="/cashier/bookings" element={<RequireRole roles={['CASHIER', 'ADMIN']}><CashierBookingsPage /></RequireRole>} />
      <Route path="/floor" element={<RequireRole roles={['ADMIN', 'FLOOR_ADMIN']}><FloorPage /></RequireRole>} />
      <Route path="/admin/*" element={<RequireRole roles={['ADMIN']}><AdminPage /></RequireRole>} />
      <Route path="/board" element={<BoardPage />} />
    </Routes>
    </Suspense>
  )
}
