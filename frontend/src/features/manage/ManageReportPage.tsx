import { useTranslation } from 'react-i18next'
import { AnalyticsSection, REPORTS } from '../admin/AnalyticsSection'
import { StaffShell } from '../staff/StaffShell'
import { ManagerTabs } from './ManageCooksPage'

/** Отчёт своей точки /manage/report (ТЗ §4 «отчёт по точке», AT-13b): те же отчёты, что у админа, только по своей точке. */
export function ManageReportPage() {
  const { t } = useTranslation()
  return (
    <StaffShell title={t('manage.report')} actions={<ManagerTabs />}>
      <div className="p-4 lg:p-8">
        <AnalyticsSection basePath="/api/manage/reports" reports={REPORTS.filter((r) => r !== 'booking-occupancy' && r !== 'payments')} title={t('manage.report')} />
      </div>
    </StaffShell>
  )
}
