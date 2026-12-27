import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, apiBlob, saveBlob, type OrderSchemas } from '../../api/client'
import { bishkekParts } from '../../components/bishkekTime'
import { QueryState } from '../../components/QueryState'
import { SelectField, TextField } from './Fields'

/** Отчёты ТЗ §6.13: заполняемость брони считает core (там брони), остальные — order (там заказы). */
export const REPORTS = ['revenue', 'payments', 'average-check', 'top-dishes', 'cooking-time', 'hourly-load', 'booking-occupancy'] as const
const GROUP_BY = ['day', 'venue', 'type', 'source'] as const
/** Оплаты (R4): по способу или по сотруднику, отметившему оплату; только весь фуд-холл. */
const PAYMENTS_BY = ['method', 'staff'] as const
export type Report = (typeof REPORTS)[number]

const serviceOf = (report: Report) => (report === 'booking-occupancy' ? 'core' : 'order')

/**
 * Аналитика админа /admin/analytics (ТЗ §6.13, AT-14b-analytics): отчёт, период, группировка выручки,
 * таблица и скачивание CSV (тот же отчёт с `Accept: text/csv`).
 */
export function AnalyticsSection({ basePath = '/api/admin/reports', reports = REPORTS, title }: {
  /** Менеджер точки — `/api/manage/reports` (отчёт своей точки, AT-13b). */
  basePath?: string
  reports?: readonly Report[]
  title?: string
} = {}) {
  const { t } = useTranslation()
  const today = bishkekParts().date
  const [report, setReport] = useState<Report>('revenue')
  const [from, setFrom] = useState(today.slice(0, 8) + '01')
  const [to, setTo] = useState(today)
  const [groupBy, setGroupBy] = useState<(typeof GROUP_BY)[number]>('day')
  const [paymentsBy, setPaymentsBy] = useState<(typeof PAYMENTS_BY)[number]>('method')
  const [csvError, setCsvError] = useState('')
  const group = report === 'revenue' ? `&groupBy=${groupBy}` : report === 'payments' ? `&groupBy=${paymentsBy}` : ''
  const path = `${basePath}/${report}?from=${from}&to=${to}${group}`
  const table = useQuery({
    queryKey: ['report', path],
    queryFn: () => api<OrderSchemas['ReportTable']>(serviceOf(report), path),
    enabled: !!from && !!to,
  })

  const downloadCsv = async () => {
    setCsvError('')
    try {
      saveBlob(await apiBlob(serviceOf(report), path, { headers: { Accept: 'text/csv' } }), `${report}_${from}_${to}.csv`)
    } catch (e) {
      setCsvError(e instanceof Error ? e.message : String(e))
    }
  }

  // коды из отчёта → подписи: тип заказа и строка «итого»
  const cell = (column: string, value: string) =>
    column === 'source' ? t(`orderSource.${value}`) : column === 'type' ? t(`orderType.${value}`) : column === 'method' && value !== 'total' ? t(`payMethod.${value}`)
      : value === 'online' ? t('admin.onlineStaff') : value === 'total' ? t('admin.total') : value

  return (
    <section aria-labelledby="admin-section">
      <h2 id="admin-section" className="mb-4 text-2xl font-semibold">{title ?? t('admin.analytics')}</h2>
      <div className="mb-4 grid gap-3 rounded-2xl bg-white p-4 sm:grid-cols-2 lg:grid-cols-4">
        <SelectField label={t('admin.report')} value={report} onChange={(r) => setReport(r as Report)}>
          {reports.map((r) => <option key={r} value={r}>{t(`admin.reports.${r}`)}</option>)}
        </SelectField>
        <TextField label={t('admin.from')} type="date" value={from} max={to} onChange={setFrom} required />
        <TextField label={t('admin.to')} type="date" value={to} min={from} onChange={setTo} required />
        {report === 'revenue' && (
          <SelectField label={t('admin.groupBy')} value={groupBy} onChange={(g) => setGroupBy(g as typeof groupBy)}>
            {GROUP_BY.map((g) => <option key={g} value={g}>{t(`admin.groupBys.${g}`)}</option>)}
          </SelectField>
        )}
        {report === 'payments' && (
          <SelectField label={t('admin.groupBy')} value={paymentsBy} onChange={(g) => setPaymentsBy(g as typeof paymentsBy)}>
            {PAYMENTS_BY.map((g) => <option key={g} value={g}>{t(`admin.groupBys.${g}`)}</option>)}
          </SelectField>
        )}
      </div>
      <QueryState isLoading={table.isLoading} error={table.error} onRetry={() => void table.refetch()} />
      {table.data && (
        <>
          <div className="mb-3 flex flex-wrap items-center gap-3">
            <button type="button" onClick={() => void downloadCsv()} className="btn btn-secondary">{t('admin.csv')}</button>
            {csvError && <span role="alert" className="text-st-cancel-ink">{csvError}</span>}
          </div>
          {table.data.rows.length === 0 ? (
            <p className="rounded-2xl bg-white p-4 text-muted">{t('admin.noData')}</p>
          ) : (
            <div className="overflow-x-auto rounded-2xl bg-white">
              <table className="w-full text-left">
                <thead className="bg-st-new text-sm">
                  <tr>{table.data.columns.map((c) => <th key={c} scope="col" className="p-3">{t(`admin.cols.${c}`)}</th>)}</tr>
                </thead>
                <tbody>
                  {table.data.rows.map((row, i) => (
                    <tr key={i} className={`border-t border-st-new ${row[0] === 'total' ? 'font-semibold' : ''}`}>
                      {row.map((v, j) => <td key={j} className="p-3 tabular-nums">{cell(table.data.columns[j], v)}</td>)}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
    </section>
  )
}
