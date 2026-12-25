import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Link } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type Schemas } from '../../api/client'
import { useClaims } from '../../auth/RequireRole'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { StaffShell } from '../staff/StaffShell'
import { ManagerTabs } from './ManageCooksPage'
import { StopToggle } from './ManageMenuPage'

/**
 * Стоп-лист /stop-list (ТЗ §6.2 «стоп-лист вручную», BK-07; AT-13b): повар и менеджер своей точки одной кнопкой ставят
 * блюдо или вариант на стоп и возвращают. Список — меню гостя своей точки (повару /api/manage/dishes закрыт); блюда вне
 * окна расписания гость сейчас и так не видит. В начале рабочего дня сервер сам снимает всё со стопа.
 */
export function StopListPage() {
  const { t } = useTranslation()
  const l = useLocalized()
  const { venueId } = useClaims()
  const queryClient = useQueryClient()
  const venues = useQuery({ queryKey: ['venues'], queryFn: () => api<Schemas['Venue'][]>('core', '/api/venues', { auth: false }) })
  const slug = venues.data?.find((v) => v.id === venueId)?.slug
  const menu = useQuery({
    queryKey: ['menu', slug],
    queryFn: () => api<Schemas['Menu']>('core', `/api/venues/${encodeURIComponent(slug!)}/menu`, { auth: false }),
    enabled: !!slug,
  })
  const refresh = () => void queryClient.invalidateQueries({ queryKey: ['menu', slug] })

  return (
    <StaffShell title={t('manage.stopList')} actions={<><ManagerTabs /><Link to="/kitchen" className="btn text-cream">{t('manage.kitchen')}</Link></>}>
      <div className="p-4 lg:p-8">
        {!venueId && <p role="alert">{t('kitchen.noVenue')}</p>}
        <QueryState isLoading={venues.isLoading || menu.isLoading} error={venues.error ?? menu.error} onRetry={refresh} />
        <p className="mb-4 text-sm text-muted">{t('manage.stopListHint')}</p>
        {menu.data?.categories.filter((c) => c.dishes.length > 0).map((category) => (
          <section key={category.id} className="mb-6" aria-labelledby={`stop-cat-${category.id}`}>
            <h2 id={`stop-cat-${category.id}`} className="mb-2 text-lg font-semibold">{l(category.name)}</h2>
            <ul className="grid gap-2">
              {category.dishes.map((dish) => (
                <li key={dish.id} className="rounded-xl bg-white p-3">
                  <div className="flex items-center justify-between gap-3">
                    <span className={dish.available ? 'font-medium' : 'font-medium text-muted line-through'}>{l(dish.name)}</span>
                    <StopToggle path={`/api/manage/dishes/${dish.id}/availability`} available={dish.available} name={l(dish.name)} onDone={refresh} />
                  </div>
                  {dish.modifierGroups.flatMap((g) => g.options).map((option) => (
                    <div key={option.id} className="ml-4 mt-1 flex items-center justify-between gap-3 text-sm">
                      <span className={option.available ? '' : 'text-muted line-through'}>{l(option.name)}</span>
                      <StopToggle path={`/api/manage/modifier-options/${option.id}/availability`} available={option.available} name={l(option.name)} onDone={refresh} />
                    </div>
                  ))}
                </li>
              ))}
            </ul>
          </section>
        ))}
      </div>
    </StaffShell>
  )
}
