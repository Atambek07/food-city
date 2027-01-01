import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'
import { QueryState } from '../../components/QueryState'
import { useMoney } from '../../components/useMoney'
import { decimalInput } from '../menu/money'
import { problemText } from '../../api/problem'

type Report = OrderSchemas['CashShiftReport']
type Mode = 'move' | 'close' | null

/**
 * Кассовая смена (R4b, ТЗ §6.7): без открытой смены наличные не принимаются. Открыть с остатком, внести/изъять
 * с причиной, закрыть с пересчитанной суммой — сервер считает «ожидается» и расхождение.
 */
const useShift = () => useQuery({
  queryKey: ['cashShift'],
  queryFn: () => api<{ current: Report | null }>('order', '/api/cashier/shift'),
  refetchInterval: 60_000,
})

/** Своя кассовая смена открыта? Пока не знаем — не блокируем (решит сервер). Наличные без смены принять некуда. */
export function useCashierShiftOpen(): boolean {
  const shift = useShift()
  return !shift.data || shift.data.current !== null
}

export function CashShiftPanel() {
  const { t } = useTranslation()
  const money = useMoney()
  const queryClient = useQueryClient()
  const [mode, setMode] = useState<Mode>(null)
  const [amount, setAmount] = useState('')
  const [reason, setReason] = useState('')
  const [type, setType] = useState<'IN' | 'OUT'>('IN')
  const [closed, setClosed] = useState<Report | null>(null)

  const shift = useShift()
  const send = useMutation({
    mutationFn: ({ path, body }: { path: string; body: unknown }) =>
      api<Report>('order', `/api/cashier/shift/${path}`, { method: 'POST', body: JSON.stringify(body) }),
    onSuccess: (report) => {
      setMode(null)
      setAmount('')
      setReason('')
      setClosed(report.closedAt ? report : null)
      return queryClient.invalidateQueries({ queryKey: ['cashShift'] })
    },
  })
  const toggle = (next: Mode) => {
    send.reset()
    setAmount('')
    setMode(mode === next ? null : next)
  }
  const current = shift.data?.current

  if (shift.isLoading || shift.error) {
    return <QueryState isLoading={shift.isLoading} error={shift.error} onRetry={() => void shift.refetch()} />
  }

  return (
    <section aria-label={t('cashShift.title')} className="mb-4 grid gap-3 rounded-2xl bg-white p-4">
      {closed && (
        <p role="status" className={`rounded-xl p-3 ${Number(closed.discrepancy) === 0 ? 'bg-st-ready text-st-ready-ink' : 'bg-st-cancel text-st-cancel-ink'}`}>
          {t('cashShift.result', { expected: money(String(closed.expected)), counted: money(String(closed.counted)) })}{' '}
          <strong className="tabular-nums">
            {Number(closed.discrepancy) === 0 ? t('cashShift.exact')
              : t(Number(closed.discrepancy) < 0 ? 'cashShift.short' : 'cashShift.over', { sum: money(String(Math.abs(Number(closed.discrepancy)))) })}
          </strong>
        </p>
      )}
      {current ? (
        <>
          <div className="flex flex-wrap items-baseline justify-between gap-2">
            <p className="font-semibold">
              {t('cashShift.openSince', { time: new Date(current.openedAt).toLocaleTimeString('ru-RU', { hour: '2-digit', minute: '2-digit' }) })}
            </p>
            <p>{t('cashShift.expected')}: <strong className="text-lg tabular-nums">{money(String(current.expected))}</strong></p>
          </div>
          <p className="text-sm text-muted tabular-nums">
            {t('cashShift.float')} {money(String(current.openingFloat))} · {t('payMethod.CASH')} {money(String(current.cashSales))} · {t('payMethod.CARD')} {money(String(current.cardSales))} · {t('payMethod.QR')} {money(String(current.qrSales))} · {t('cashShift.in')} {money(String(current.cashIn))} · {t('cashShift.out')} {money(String(current.cashOut))}
          </p>
          <div className="flex flex-wrap gap-2">
            <button type="button" aria-expanded={mode === 'move'} onClick={() => toggle('move')} className="btn btn-secondary">{t('cashShift.move')}</button>
            <button type="button" aria-expanded={mode === 'close'} onClick={() => toggle('close')} className="btn btn-secondary">{t('cashShift.close')}</button>
          </div>
          {mode === 'move' && (
            <form className="grid gap-2" onSubmit={(e) => { e.preventDefault(); send.mutate({ path: 'movements', body: { type, amount, reason } }) }}>
              <div role="group" aria-label={t('cashShift.move')} className="grid grid-cols-2 gap-2">
                {(['IN', 'OUT'] as const).map((m) => (
                  <button key={m} type="button" aria-pressed={type === m} onClick={() => setType(m)} className={`btn ${type === m ? 'btn-primary' : 'btn-secondary'}`}>{t(m === 'IN' ? 'cashShift.in' : 'cashShift.out')}</button>
                ))}
              </div>
              <label className="font-medium">{t('cashShift.amount')}
                <input required value={amount} onChange={(e) => setAmount(decimalInput(e.target.value))} inputMode="decimal" className="field mt-1 tabular-nums" />
              </label>
              <label className="font-medium">{t('cashShift.reason')}
                <input required value={reason} onChange={(e) => setReason(e.target.value)} maxLength={200} className="field mt-1" />
              </label>
              <button type="submit" disabled={send.isPending} className="btn btn-primary">{t('cashShift.save')}</button>
            </form>
          )}
          {mode === 'close' && (
            <form className="grid gap-2" onSubmit={(e) => { e.preventDefault(); send.mutate({ path: 'close', body: { counted: amount } }) }}>
              <label className="font-medium">{t('cashShift.counted')}
                <input required value={amount} onChange={(e) => setAmount(decimalInput(e.target.value))} inputMode="decimal" className="field mt-1 tabular-nums" />
              </label>
              <button type="submit" disabled={send.isPending} className="btn btn-primary">{t('cashShift.closeConfirm')}</button>
            </form>
          )}
        </>
      ) : (
        <form className="flex flex-wrap items-end gap-2" onSubmit={(e) => { e.preventDefault(); send.mutate({ path: 'open', body: { openingFloat: amount || '0' } }) }}>
          <p className="w-full font-semibold">{t('cashShift.notOpen')}</p>
          <label className="flex-1 font-medium">{t('cashShift.float')}
            <input value={amount} onChange={(e) => setAmount(decimalInput(e.target.value))} inputMode="decimal" placeholder="0" className="field mt-1 tabular-nums" />
          </label>
          <button type="submit" disabled={send.isPending} className="btn btn-primary">{t('cashShift.open')}</button>
        </form>
      )}
      {send.error && <p role="alert" className="rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(send.error, t)}</p>}
    </section>
  )
}
