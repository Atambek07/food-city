import { TabletPage } from './features/tablet/TabletPage'
import { Route, Routes } from 'react-router'
import { HomePage } from './features/home/HomePage'
import { MenuPage } from './features/menu/MenuPage'
import { GuestLayout } from './features/guest/GuestLayout'
import { TablePage } from './features/table/TablePage'
import { CartPage } from './features/cart/CartPage'
import { CheckoutPage } from './features/checkout/CheckoutPage'
import { PayPage } from './features/pay/PayPage'
import { BankPage } from './features/bank/BankPage'
import { StatusPage } from './features/status/StatusPage'
import { LoginPage } from './features/account/LoginPage'
import { RegisterPage } from './features/account/RegisterPage'
import { MePage } from './features/account/MePage'
import { PrivacyPage } from './features/privacy/PrivacyPage'
import { RequireRole } from './auth/RequireRole'
import { useClearOnLogout } from './auth/useClearOnLogout'
import { StaffLoginPage } from './features/staff/StaffLoginPage'
import { KitchenPage } from './features/kitchen/KitchenPage'
import { ManageCooksPage, ManagerTabs } from './features/manage/ManageCooksPage'
import { ManageHoursPage } from './features/manage/ManageHoursPage'
import { ManageMenuPage } from './features/manage/ManageMenuPage'
import { StopListPage } from './features/manage/StopListPage'
import { ManageReportPage } from './features/manage/ManageReportPage'
import { ManageReviewsPage } from './features/reviews/Reviews'
import { WaiterPage } from './features/waiter/WaiterPage'
import { CashierPage } from './features/cashier/CashierPage'
import { AdminPage } from './features/admin/AdminPage'
import { FloorPage } from './features/floor/FloorPage'
import { BoardPage } from './features/board/BoardPage'
import { BookingPage } from './features/booking/BookingPage'
import { ReservationPage } from './features/booking/ReservationPage'
import { CashierBookingsPage } from './features/cashier/CashierBookingsPage'
import { CashierDeliveryPage } from './features/cashier/CashierDeliveryPage'

export default function App() {
  useClearOnLogout()
  return (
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
      <Route path="/manage/reviews" element={<RequireRole roles={['VENUE_MANAGER']}><ManageReviewsPage tabs={<ManagerTabs />} /></RequireRole>} />
      <Route path="/waiter" element={<RequireRole roles={['WAITER']}><WaiterPage /></RequireRole>} />
      <Route path="/cashier" element={<RequireRole roles={['CASHIER']}><CashierPage /></RequireRole>} />
      <Route path="/cashier/delivery" element={<RequireRole roles={['CASHIER']}><CashierDeliveryPage /></RequireRole>} />
      <Route path="/cashier/bookings" element={<RequireRole roles={['CASHIER', 'ADMIN']}><CashierBookingsPage /></RequireRole>} />
      <Route path="/floor" element={<RequireRole roles={['ADMIN', 'FLOOR_ADMIN']}><FloorPage /></RequireRole>} />
      <Route path="/admin/*" element={<RequireRole roles={['ADMIN']}><AdminPage /></RequireRole>} />
      <Route path="/board" element={<BoardPage />} />
    </Routes>
  )
}
