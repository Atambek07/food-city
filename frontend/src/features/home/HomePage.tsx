import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type Schemas } from '../../api/client'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { bishkekParts } from '../../components/bishkekTime'

/** Главная (дизайн V2-Home): точки фуд-холла с часами и рейтингом, доставка (GET /api/venues). */
export function HomePage() {
  const { t } = useTranslation()
  const l = useLocalized()
  const venues = useQuery({ queryKey: ['venues'], queryFn: () => api<Schemas['Venue'][]>('core', '/api/venues') })

  return (
    <main className="p-4 pb-8">
      <h1 className="text-3xl font-extrabold leading-tight tracking-tight">{t('home.title')}</h1>
      <p className="mt-1 text-muted">{t('home.subtitle')}</p>

      {venues.isLoading && (
        <div role="status" aria-label={t('app.loading')} className="mt-4 grid gap-3">
          <div className="h-28 animate-pulse rounded-3xl bg-peach/60" />
          <div className="h-28 animate-pulse rounded-3xl bg-peach/60" />
        </div>
      )}
      <QueryState isLoading={false} error={venues.error} onRetry={() => void venues.refetch()} />

      <ul className="mt-4 grid gap-3 sm:grid-cols-2">
        {venues.data?.map((venue) => (
          <li key={venue.id}>
            <Link
              to={`/v/${venue.slug}`}
              className={`block min-h-28 rounded-3xl p-4 ${venue.isOpenNow ? 'bg-peach' : 'border border-muted/30 bg-white'}`}
            >
              <span className="block text-xl font-extrabold tracking-tight text-brand">{l(venue.name)}</span>
              <span className={`mt-1 block text-sm font-semibold ${venue.isOpenNow ? 'text-ink' : 'text-muted'}`}>
                <VenueHoursText venue={venue} />
                {venue.ratingCount > 0 && <span className="tabular-nums"> · ★ {venue.ratingAvg.toFixed(1)}</span>}
              </span>
              {venue.description && <span className="mt-1 block text-sm text-muted">{l(venue.description)}</span>}
            </Link>
          </li>
        ))}
      </ul>

      {venues.data && (
        <>
          <p className="mt-6 rounded-2xl bg-white p-4 text-sm">{t('home.playground')}</p>
          <Link to="/checkout?type=DELIVERY" className="btn btn-secondary mt-3 w-full">{t('home.delivery')}</Link>
        </>
      )}
    </main>
  )
}

/** «Круглосуточно», «Открыто до 00:00», «Временно закрыто» или «Закрыто» — чтобы не открывать меню зря. */
export function VenueHoursText({ venue }: { venue: Schemas['Venue'] }) {
  const { t } = useTranslation()
  if (venue.isPaused) return <>{t('home.paused')}</>
  if (!venue.isOpenNow) return <>{t('home.closedNow')}</>
  const today = venue.hours.find((h) => h.dayOfWeek === bishkekParts().dow)
  if (!today) return <>{t('home.open')}</>
  if (today.openTime === '00:00' && today.closeTime === '24:00') return <>{t('home.allDay')}</>
  return <>{t('home.openUntil', { time: today.closeTime === '24:00' ? '00:00' : today.closeTime })}</>
}
