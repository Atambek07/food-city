import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'
import { Dialog } from '../../components/Dialog'
import { useColleagues } from './StaffRequests'
import { minutesSince } from './roles'
import { problemText } from '../../api/problem'

type MyShifts = OrderSchemas['MyShifts']

/** «ч мин» без секунд: 3 ч 05 мин */
export function hoursMinutes(total: number): string {
  const h = Math.floor(total / 60)
  const m = total % 60
  return h > 0 ? `${h} ч ${String(m).padStart(2, '0')} мин` : `${m} мин`
}

/**
 * Смена сотрудника (ТЗ v1.0 §6.4): статус текстом и кнопки «Начать смену / Перерыв / Вернуться / Закончить».
 * Ошибку сервера (например, «незакрытые столы») показывает здесь же, а не в общем баннере.
 */
export function ShiftBar() {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const shifts = useQuery({ queryKey: ['shift', 'me'], queryFn: () => api<MyShifts>('order', '/api/staff/shifts/me'), refetchInterval: 60_000 })
  const [choosing, setChoosing] = useState(false)
  const [substitute, setSubstitute] = useState('')
  const colleagues = useColleagues(choosing)
  const act = useMutation({
    mutationFn: (path: string) => api('order', `/api/staff/shifts/${path}`, {
      method: 'POST',
      body: path === 'break/start' && substitute ? JSON.stringify({ substituteUserId: Number(substitute) }) : undefined,
    }),
    onSuccess: () => {
      setChoosing(false)
      setSubstitute('')
      void queryClient.invalidateQueries({ queryKey: ['staffChat'] })
      void queryClient.invalidateQueries({ queryKey: ['shift'] })
      void queryClient.invalidateQueries({ queryKey: ['visits'] })
    },
  })
  const current = shifts.data?.current ?? null
  // пока статус грузится, кнопок нет совсем: полупрозрачная «Начать смену» читалась как недоступная
  const busy = act.isPending
  if (shifts.isLoading) return <section aria-label={t('shift.title')} className="min-h-16 border-b border-ink/10 bg-white" />
  return (
    <section aria-label={t('shift.title')} className="border-b border-ink/10 bg-white px-4 py-2">
      {/* одна строка во всех состояниях: смена не сдвигает вкладки и список под пальцем */}
      <div className="flex min-h-12 items-center gap-2">
        {/* статус и время двумя строками: время не обрезается рядом с двумя кнопками */}
        <p className="mr-auto grid min-w-0 leading-tight" role="status">
          {!current && <span className="font-semibold">{t('shift.off')}</span>}
          {current?.status === 'ON_SHIFT' && (
            <><span className="font-semibold text-st-ready-ink">{t('shift.on')}</span><span className="text-sm text-muted tabular-nums">{hoursMinutes(current.workedMinutes)}</span></>
          )}
          {current?.status === 'ON_BREAK' && (
            <><span className="font-semibold text-st-cooking-ink">{t('shift.break')}</span><span className="text-sm text-muted tabular-nums">{t('staff.minutes', { n: minutesSince(current.breakStartedAt) })}</span></>
          )}
        </p>
        {!current && <button type="button" disabled={busy} onClick={() => act.mutate('start')} className="btn btn-primary">{t('shift.start')}</button>}
        {current?.status === 'ON_SHIFT' && (
          <>
            <button type="button" disabled={busy} onClick={() => {
              if (current.role === 'WAITER') { act.reset(); setSubstitute(''); setChoosing(true) }
              else act.mutate('break/start')
            }} className="btn btn-secondary px-3">{t('shift.breakStart')}</button>
            <button type="button" disabled={busy} onClick={() => act.mutate('end')} className="btn border border-ink/20 px-3">{t('shift.end')}</button>
          </>
        )}
        {current?.status === 'ON_BREAK' && <button type="button" disabled={busy} onClick={() => act.mutate('break/end')} className="btn btn-primary">{t('shift.breakEnd')}</button>}
      </div>
      {choosing && (
        <Dialog title={t('shift.breakStart')} onClose={() => setChoosing(false)} error={act.error ?? colleagues.error}>
          <label>{t('breakCover.who')}
            <select className="field mt-1 min-h-12" value={substitute} onChange={e => setSubstitute(e.target.value)}>
              <option value="">{t('breakCover.none')}</option>
              {colleagues.data?.filter(c => c.status === 'ON_SHIFT').map(c => <option key={c.userId} value={c.userId}>{c.name}</option>)}
            </select>
          </label>
          <div className="mt-4 flex gap-2">
            <button type="button" className="btn btn-secondary min-h-12" onClick={() => setChoosing(false)}>{t('staff.back')}</button>
            <button type="button" className="btn btn-primary min-h-12" disabled={busy} onClick={() => act.mutate('break/start')}>{t('staff.confirm')}</button>
          </div>
        </Dialog>
      )}
      {!choosing && act.error && <p role="alert" className="mt-2 rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(act.error, t)}</p>}
    </section>
  )
}
