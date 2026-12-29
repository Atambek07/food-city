import { useCurrentTable } from '../../stores/table'
import { useCart } from '../../stores/cart'
import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type Schemas } from '../../api/client'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { bishkekParts } from '../../components/bishkekTime'
import { Icon } from '../../components/Icon'

/** Главная (дизайн V2-Home): точки фуд-холла с часами и рейтингом, доставка (GET /api/venues). */
export function HomePage() {
  const table = useCurrentTable()
  const hasCart = useCart((s) => s.lines.length > 0)
  const { t } = useTranslation()
  const l = useLocalized()
  const venues = useQuery({ queryKey: ['venues'], queryFn: () => api<Schemas['Venue'][]>('core', '/api/venues') })

  return (
    <main className="p-4 pb-8">
      <h1 className="text-3xl font-semibold leading-tight tracking-tight">{t('home.title')}</h1>
      {/* признаки именно этого места — факты владельца (PRODUCT.md), без них главная неотличима от агрегатора */}
      <p className="mt-2 text-sm font-semibold text-brand">{t('home.claims')}</p>
      <p className="mt-1 text-muted">{t(table ? 'table.waiter' : 'home.subtitle')}</p>

      {venues.isLoading && (
        <div role="status" aria-label={t('app.loading')} className="mt-4 grid gap-3">
          <div className="h-24 animate-pulse rounded-2xl bg-peach/60" />
          <div className="h-24 animate-pulse rounded-2xl bg-peach/60" />
        </div>
      )}
      <QueryState isLoading={false} error={venues.error} onRetry={() => void venues.refetch()} />

      <ul className="mt-4 grid gap-3 sm:grid-cols-2">
        {venues.data?.map((venue) => (
          <li key={venue.id}>
            <Link
              to={`/v/${venue.slug}`}
              className={`press flex min-h-24 items-center justify-between gap-3 rounded-2xl p-5 ${venue.isOpenNow ? 'bg-peach hover:bg-peach/70' : 'bg-white ring-1 ring-ink/10'}`}
            >
              <span className="min-w-0">
              <span className="block text-xl font-semibold text-brand">{l(venue.name)}</span>
              <span className={`mt-1 flex items-center gap-2 text-sm font-medium ${venue.isOpenNow ? 'text-ink' : 'text-muted'}`}>
                <span aria-hidden="true" className={`h-2 w-2 shrink-0 rounded-full ${venue.isOpenNow && !venue.isPaused ? 'bg-st-ready-ink' : 'bg-muted/50'}`} />
                <VenueHoursText venue={venue} />
                {venue.ratingCount > 0 && <span className="tabular-nums"> · ★ {venue.ratingAvg.toFixed(1)}</span>}
              </span>
              {venue.description && <span className="mt-1 block text-sm text-muted">{l(venue.description)}</span>}
              </span>
              <span className="shrink-0 text-brand"><Icon name="chevron" /></span>
            </Link>
          </li>
        ))}
      </ul>

      {/* с телефона гость делает две вещи: доставку (список точек выше) и бронь; «Доставка» с пустой корзиной вела в «Корзина пуста» */}
      {venues.data && !table && (
        <section className="mt-6 grid gap-3">
          {hasCart && <Link to="/checkout" className="btn btn-secondary min-h-12 w-full">{t('home.delivery')}</Link>}
          <Link to="/booking" className="press flex min-h-24 items-center justify-between gap-3 rounded-2xl bg-brand p-5 text-cream">
            <span>
              <span className="block text-xl font-semibold">{t('booking.title')}</span>
              <span className="mt-1 block text-sm text-peach">{t('home.bookingHint')}</span>
            </span>
            <span className="shrink-0"><Icon name="chevron" /></span>
          </Link>
        </section>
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
