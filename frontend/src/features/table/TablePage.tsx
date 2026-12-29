import { useEffect } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, ApiError, type Schemas } from '../../api/client'
import { problemText } from '../../api/problem'
import { useLocalized } from '../../components/useLocalized'
import { useTable } from '../../stores/table'
import { GuestVisitPanel, useGuestVisit } from './GuestVisitPanel'

export function TablePage() {
  const { t } = useTranslation()
  const l = useLocalized()
  const { tableToken = '' } = useParams()
  const { setTable, clearTable } = useTable()
  const table = useQuery({
    queryKey: ['table', tableToken],
    queryFn: () => api<Schemas['TablePublic']>('core', `/api/tables/${encodeURIComponent(tableToken)}`, { auth: false }),
    retry: false,
  })
  const invalid = table.error instanceof ApiError && table.error.status === 404
  // главная кнопка одна: пока стол не открыт — меню, когда гостя обслуживают — «Позвать официанта»
  const visitOpen = !!useGuestVisit(tableToken).data

  useEffect(() => {
    if (table.data) setTable({ qrToken: tableToken, number: table.data.number, hallName: table.data.hall.name })
    else if (invalid) clearTable()
  }, [table.data, invalid, tableToken, setTable, clearTable])

  return (
    <main className="flex min-h-[70dvh] flex-col justify-center gap-6 p-6">
      {table.isLoading && (
        <div role="status" aria-label={t('app.loading')} className="h-48 animate-pulse rounded-2xl bg-peach/60" />
      )}
      {table.data && (
        <>
          <section className="rounded-2xl bg-white p-6 text-center shadow-sm">
            <p className="font-semibold text-muted">{t('table.youAt')}</p>
            <h1 className="ticket mt-2 text-6xl font-semibold tracking-tight tabular-nums text-brand">{table.data.number}</h1>
            <p className="mt-2">{t('table.hintWaiter', { hall: l(table.data.hall.name) })}</p>
          </section>
          <GuestVisitPanel qrToken={tableToken} />
          <Link to="/" className={visitOpen ? 'btn btn-secondary min-h-12' : 'btn btn-primary min-h-14 text-lg'}>{t('table.openMenu')}</Link>
        </>
      )}
      {invalid && (
        <section role="alert" className="rounded-2xl bg-white p-6 text-center">
          <h1 className="text-xl font-semibold">{t('table.invalidTitle')}</h1>
          <p className="mt-2 text-muted">{t('table.invalidText')}</p>
          <Link to="/" className="btn btn-primary mt-4 w-full">{t('table.toHome')}</Link>
        </section>
      )}
      {table.error && !invalid && (
        <div role="alert" className="rounded-2xl bg-white p-6 text-center">
          <p>{problemText(table.error, t)}</p>
          <button type="button" onClick={() => void table.refetch()} className="btn btn-primary mt-4">{t('app.retry')}</button>
        </div>
      )}
    </main>
  )
}
