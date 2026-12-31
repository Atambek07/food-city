import { useTranslation } from 'react-i18next'
import { useClaims } from '../../auth/RequireRole'
import { OrdersSection } from '../admin/OrdersSection'
import { StaffShell } from '../staff/StaffShell'
import { ManagerTabs } from './ManageCooksPage'

/** Заказы своей точки /manage/orders: тот же список, что у админа, точка — из токена. */
export function ManageOrdersPage() {
  const { t } = useTranslation()
  const { venueId } = useClaims()
  return (
    <StaffShell title={t('manage.orders')} actions={<ManagerTabs />}>
      <div className="p-4 lg:p-8">
        {venueId ? <OrdersSection venueId={venueId} title={t('manage.orders')} /> : <p role="alert">{t('admin.noOrders')}</p>}
      </div>
    </StaffShell>
  )
}
