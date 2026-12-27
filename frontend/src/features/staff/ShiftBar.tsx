import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'
import { minutesSince } from './roles'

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
  const act = useMutation({
    mutationFn: (path: string) => api('order', `/api/staff/shifts/${path}`, { method: 'POST' }),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['shift'] })
      void queryClient.invalidateQueries({ queryKey: ['visits'] })
    },
  })
  const current = shifts.data?.current ?? null
  const busy = act.isPending || shifts.isLoading
  return (
    <section aria-label={t('shift.title')} className="border-b border-ink/10 bg-white px-4 py-3">
      <div className="flex flex-wrap items-center gap-2">
        <p className="mr-auto" role="status">
          {!current && <span className="font-semibold">{t('shift.off')}</span>}
          {current?.status === 'ON_SHIFT' && (
            <><span className="font-semibold text-st-ready-ink">{t('shift.on')}</span> <span className="text-muted tabular-nums">· {hoursMinutes(current.workedMinutes)}</span></>
          )}
          {current?.status === 'ON_BREAK' && (
            <><span className="font-semibold text-st-cooking-ink">{t('shift.break')}</span> <span className="text-muted tabular-nums">· {t('staff.minutes', { n: minutesSince(current.breakStartedAt) })}</span></>
          )}
        </p>
        {!current && <button type="button" disabled={busy} onClick={() => act.mutate('start')} className="btn btn-primary">{t('shift.start')}</button>}
        {current?.status === 'ON_SHIFT' && (
          <>
            <button type="button" disabled={busy} onClick={() => act.mutate('break/start')} className="btn btn-secondary">{t('shift.breakStart')}</button>
            <button type="button" disabled={busy} onClick={() => act.mutate('end')} className="btn border border-ink/20">{t('shift.end')}</button>
          </>
        )}
        {current?.status === 'ON_BREAK' && <button type="button" disabled={busy} onClick={() => act.mutate('break/end')} className="btn btn-primary">{t('shift.breakEnd')}</button>}
      </div>
      {act.error && <p role="alert" className="mt-2 rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{act.error.message}</p>}
    </section>
  )
}
