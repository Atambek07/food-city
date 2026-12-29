import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type Schemas } from '../../api/client'
import { useClaims } from '../../auth/RequireRole'
import { QueryState } from '../../components/QueryState'
import { StaffShell } from '../staff/StaffShell'
import { ManagerTabs } from './ManageCooksPage'
import { problemText } from '../../api/problem'

type Day = { dayOfWeek: number; open: boolean; openTime: string; closeTime: string }
const DAYS = [1, 2, 3, 4, 5, 6, 7]

/** Неделя для формы: дня нет в расписании — «выходной» (по умолчанию 10:00–24:00, если его включат). */
export function toForm(hours: Schemas['VenueHours'][]): Day[] {
  return DAYS.map((d) => {
    const h = hours.find((x) => x.dayOfWeek === d)
    return { dayOfWeek: d, open: !!h, openTime: h?.openTime ?? '10:00', closeTime: h?.closeTime ?? '24:00' }
  })
}

/** Форма → тело PUT: только рабочие дни; «24:00» — до полуночи (BK-08). */
export function toRequest(week: Day[]): Schemas['VenueHours'][] {
  return week.filter((d) => d.open).map(({ dayOfWeek, openTime, closeTime }) => ({ dayOfWeek, openTime, closeTime }))
}

/**
 * Часы работы своей точки /manage/hours (ТЗ §4, §6.1; BK-08, AT-13b): по дням недели, «выходной», «24/7», закрытие
 * «24:00» = до полуночи. PUT заменяет неделю целиком; ошибки (открытие позже закрытия и т.п.) — текстом сервера.
 */
export function ManageHoursPage() {
  const { t } = useTranslation()
  const { venueId } = useClaims()
  const queryClient = useQueryClient()
  const venues = useQuery({ queryKey: ['venues'], queryFn: () => api<Schemas['Venue'][]>('core', '/api/venues', { auth: false }) })
  const venue = venues.data?.find((v) => v.id === venueId)
  const [week, setWeek] = useState<Day[] | null>(null)
  const current = week ?? (venue ? toForm(venue.hours) : null)
  const save = useMutation({
    mutationFn: (days: Day[]) => api<Schemas['VenueHours'][]>('core', `/api/manage/venues/${venueId}/hours`, { method: 'PUT', body: JSON.stringify(toRequest(days)) }),
    onSuccess: () => {
      setWeek(null)
      return queryClient.invalidateQueries({ queryKey: ['venues'] })
    },
  })
  const set = (i: number, patch: Partial<Day>) => setWeek((current ?? []).map((d, j) => (j === i ? { ...d, ...patch } : d)))

  return (
    <StaffShell title={t('manage.hours')} actions={<ManagerTabs />}>
      <div className="max-w-3xl p-4 lg:p-8">
        <QueryState isLoading={venues.isLoading} error={venues.error} onRetry={() => void venues.refetch()} />
        {save.error && <p role="alert" className="mb-3 rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(save.error, t)}</p>}
        {save.isSuccess && <p role="status" className="mb-3 rounded-xl bg-white p-3">{t('manage.hoursSaved')}</p>}
        {current && (
          <form aria-label={t('manage.hours')} className="grid gap-2 rounded-2xl bg-white p-4" onSubmit={(e) => { e.preventDefault(); save.mutate(current) }}>
            {current.map((d, i) => (
              <fieldset key={d.dayOfWeek} className="flex flex-wrap items-center gap-3">
                <legend className="sr-only">{t(`manage.day${d.dayOfWeek}`)}</legend>
                <span className="w-28 font-medium">{t(`manage.day${d.dayOfWeek}`)}</span>
                <label className="flex items-center gap-1">
                  <input type="checkbox" checked={d.open} onChange={(e) => set(i, { open: e.target.checked })} />
                  {t('manage.worksDay')}
                </label>
                {d.open && (
                  <>
                    <input type="time" aria-label={t('manage.openAt', { day: t(`manage.day${d.dayOfWeek}`) })} className="field w-auto" value={d.openTime} onChange={(e) => set(i, { openTime: e.target.value })} required />
                    <span>—</span>
                    <select aria-label={t('manage.closeAt', { day: t(`manage.day${d.dayOfWeek}`) })} className="field w-auto" value={d.closeTime === '24:00' ? '24:00' : 'time'} onChange={(e) => set(i, { closeTime: e.target.value === '24:00' ? '24:00' : '23:00' })}>
                      <option value="24:00">{t('manage.midnight')}</option>
                      <option value="time">{t('manage.earlier')}</option>
                    </select>
                    {d.closeTime !== '24:00' && (
                      <input type="time" aria-label={t('manage.closeTime', { day: t(`manage.day${d.dayOfWeek}`) })} className="field w-auto" value={d.closeTime} onChange={(e) => set(i, { closeTime: e.target.value })} required />
                    )}
                  </>
                )}
              </fieldset>
            ))}
            <div className="mt-2 flex flex-wrap gap-2">
              <button type="button" className="btn btn-secondary" onClick={() => setWeek(DAYS.map((d) => ({ dayOfWeek: d, open: true, openTime: '00:00', closeTime: '24:00' })))}>{t('manage.allWeek')}</button>
              <button type="submit" disabled={save.isPending} className="btn btn-primary">{t('admin.save')}</button>
            </div>
          </form>
        )}
      </div>
    </StaffShell>
  )
}
