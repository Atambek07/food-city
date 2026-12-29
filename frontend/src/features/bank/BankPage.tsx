import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useLocation, useNavigate, useParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'
import { problemText } from '../../api/problem'
import { safeNext } from '../../auth/safeNext'
import { useMoney } from '../../components/useMoney'

type BankPayment = OrderSchemas['BankPayment']

/**
 * Страница учебного банка `/bank/pay/{id}` (дизайн V2-Bank, AT-06): намеренно не в стиле Food City — «другой сервис»;
 * плашка «Учебный банк — деньги не списываются» (решение 2026-12-22). Пришли со страницы оплаты — после ответа вернём туда.
 */
export function BankPage() {
  const { t } = useTranslation()
  const money = useMoney()
  const navigate = useNavigate()
  const back = safeNext((useLocation().state as { back?: string } | null)?.back ?? null)
  const queryClient = useQueryClient()
  const { id = '' } = useParams()
  const path = `/bank/api/payments/${encodeURIComponent(id)}`
  const payment = useQuery({ queryKey: ['bank', id], queryFn: () => api<BankPayment>('order', path, { auth: false }), retry: false })
  const act = useMutation({
    mutationFn: (action: 'confirm' | 'decline') => api<BankPayment>('order', `${path}/${action}`, { method: 'POST', auth: false }),
    onSuccess: (p) => {
      queryClient.setQueryData(['bank', id], p)
      if (back) navigate(back, { replace: true })
    },
  })
  const p = payment.data

  return (
    <div className="min-h-dvh bg-slate-100 px-4 py-6 font-sans text-slate-900">
      <p role="note" className="mx-auto max-w-md rounded-xl border-2 border-amber-500 bg-amber-50 p-3 text-center font-semibold text-amber-900">{t('bank.training')}</p>
      <main className="mx-auto mt-4 max-w-md rounded-2xl bg-white p-6 shadow">
        <h1 className="text-xl font-semibold">{t('bank.title')}</h1>
        {payment.isLoading && <p role="status" className="mt-4 text-slate-600">{t('app.loading')}</p>}
        {payment.error && (
          <div role="alert" className="mt-4">
            <p>{problemText(payment.error, t)}</p>
            {/* банк «чужой», но тупика быть не должно: устаревшая ссылка ведёт обратно в Food City */}
            <Link to="/" className="mt-3 inline-flex min-h-11 items-center font-semibold underline">{t('app.home')}</Link>
          </div>
        )}
        {p && (
          <>
            <dl className="mt-4 grid grid-cols-[auto_1fr] gap-x-4 gap-y-2">
              <dt className="text-slate-600">{t('bank.merchant')}</dt><dd className="font-semibold">{p.merchantName}</dd>
              <dt className="text-slate-600">{t('bank.amount')}</dt><dd className="text-2xl font-semibold tabular-nums">{money(p.amount)}</dd>
              <dt className="text-slate-600">{t('bank.number')}</dt><dd className="break-all font-mono text-sm">{p.id}</dd>
            </dl>
            {p.status === 'PENDING' ? (
              <div className="mt-6 grid gap-2">
                <button type="button" onClick={() => act.mutate('confirm')} disabled={act.isPending} className="btn bg-blue-700 text-white hover:bg-blue-800">{t('bank.pay')}</button>
                <button type="button" onClick={() => act.mutate('decline')} disabled={act.isPending} className="btn border border-slate-400 text-slate-800">{t('bank.decline')}</button>
              </div>
            ) : (
              <p role="status" className="mt-6 rounded-xl bg-slate-100 p-3 text-center text-lg font-semibold">{t(`bank.status.${p.status}`)}</p>
            )}
            {act.error && <p role="alert" className="mt-3 text-red-800">{problemText(act.error, t)}</p>}
            {!back && p.status !== 'PENDING' && <p className="mt-3 text-sm text-slate-600">{t('bank.backHint')}</p>}
          </>
        )}
      </main>
    </div>
  )
}
