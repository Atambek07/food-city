import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, apiBlob, type OrderSchemas } from '../../api/client'
import { bishkekParts } from '../../components/bishkekTime'
import { QueryState } from '../../components/QueryState'
import { SelectField, TextField } from './Fields'

/** Отчёты ТЗ §6.13: заполняемость брони считает core (там брони), остальные — order (там заказы). */
const REPORTS = ['revenue', 'average-check', 'top-dishes', 'cooking-time', 'hourly-load', 'booking-occupancy'] as const
const GROUP_BY = ['day', 'venue', 'type'] as const
type Report = (typeof REPORTS)[number]

const serviceOf = (report: Report) => (report === 'booking-occupancy' ? 'core' : 'order')

/**
 * Аналитика админа /admin/analytics (ТЗ §6.13, AT-14b-analytics): отчёт, период, группировка выручки,
 * таблица и скачивание CSV (тот же отчёт с `Accept: text/csv`).
 */
export function AnalyticsSection() {
  const { t } = useTranslation()
  const today = bishkekParts().date
  const [report, setReport] = useState<Report>('revenue')
  const [from, setFrom] = useState(today.slice(0, 8) + '01')
  const [to, setTo] = useState(today)
  const [groupBy, setGroupBy] = useState<(typeof GROUP_BY)[number]>('day')
  const [csvError, setCsvError] = useState('')
  const path = `/api/admin/reports/${report}?from=${from}&to=${to}${report === 'revenue' ? `&groupBy=${groupBy}` : ''}`
  const table = useQuery({
    queryKey: ['report', path],
    queryFn: () => api<OrderSchemas['ReportTable']>(serviceOf(report), path),
    enabled: !!from && !!to,
  })

  const downloadCsv = async () => {
    setCsvError('')
    try {
      const blob = await apiBlob(serviceOf(report), path, { headers: { Accept: 'text/csv' } })
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = `${report}_${from}_${to}.csv`
      link.click()
      URL.revokeObjectURL(url)
    } catch (e) {
      setCsvError(e instanceof Error ? e.message : String(e))
    }
  }

  // коды из отчёта → подписи: тип заказа и строка «итого»
  const cell = (column: string, value: string) =>
    column === 'type' ? t(`orderType.${value}`) : value === 'total' ? t('admin.total') : value

  return (
    <section aria-labelledby="admin-section">
      <h2 id="admin-section" className="mb-4 text-2xl font-bold">{t('admin.analytics')}</h2>
      <div className="mb-4 grid gap-3 rounded-2xl bg-white p-4 sm:grid-cols-2 lg:grid-cols-4">
        <SelectField label={t('admin.report')} value={report} onChange={(r) => setReport(r as Report)}>
          {REPORTS.map((r) => <option key={r} value={r}>{t(`admin.reports.${r}`)}</option>)}
        </SelectField>
        <TextField label={t('admin.from')} type="date" value={from} max={to} onChange={setFrom} required />
        <TextField label={t('admin.to')} type="date" value={to} min={from} onChange={setTo} required />
        {report === 'revenue' && (
          <SelectField label={t('admin.groupBy')} value={groupBy} onChange={(g) => setGroupBy(g as typeof groupBy)}>
            {GROUP_BY.map((g) => <option key={g} value={g}>{t(`admin.groupBys.${g}`)}</option>)}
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
                    <tr key={i} className={`border-t border-st-new ${row[0] === 'total' ? 'font-bold' : ''}`}>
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
