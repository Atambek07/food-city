import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type Schemas } from '../../api/client'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'

/** Главная: точки фуд-холла (GET /api/venues). */
export function HomePage() {
  const { t } = useTranslation()
  const l = useLocalized()
  const venues = useQuery({ queryKey: ['venues'], queryFn: () => api<Schemas['Venue'][]>('core', '/api/venues') })

  return (
    <main className="p-4">
      <h1 className="mb-3 text-xl font-bold">{t('home.title')}</h1>
      <QueryState isLoading={venues.isLoading} error={venues.error} onRetry={() => void venues.refetch()} />
      <ul className="grid gap-3 sm:grid-cols-2">
        {venues.data?.map((venue) => (
          <li key={venue.id}>
            <Link to={`/v/${venue.slug}`} className="block rounded-xl bg-white p-4 shadow-sm">
              <span className="font-semibold">{l(venue.name)}</span>
              {!venue.isOpenNow && <span className="ml-2 text-sm text-muted">{t('home.closed')}</span>}
            </Link>
          </li>
        ))}
      </ul>
    </main>
  )
}
