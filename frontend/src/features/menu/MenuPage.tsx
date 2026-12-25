import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type Schemas } from '../../api/client'
import { VenueReviews } from '../reviews/Reviews'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { CartPanel } from '../cart/CartPanel'
import { ComboDialog } from './ComboDialog'
import { DishDialog } from './DishDialog'
import { fromCents, toCents } from './money'

type Dish = Schemas['Dish']

/**
 * ЭТАЛОННЫЙ ЭКРАН (AT-12a): меню точки /v/{slug} → карточка блюда → корзина.
 * Новый экран делай по этому образцу: useQuery + api(), QueryState, useLocalized, t() — см. docs/features/AT-12a.
 */
export function MenuPage() {
  const { slug = '' } = useParams()
  const { t } = useTranslation()
  const l = useLocalized()
  const [openDish, setOpenDish] = useState<Dish | null>(null)
  const [openCombo, setOpenCombo] = useState<Schemas['Combo'] | null>(null)
  const menu = useQuery({
    queryKey: ['menu', slug],
    queryFn: () => api<Schemas['Menu']>('core', `/api/venues/${encodeURIComponent(slug)}/menu`),
  })
  const venue = menu.data?.venue
  const dishById = new Map((menu.data?.categories ?? []).flatMap((c) => c.dishes.map((d) => [d.id, d] as const)))

  return (
    <main className="p-4 pb-40" data-venue={slug}>
      <Link to="/" className="text-sm text-accent">← {t('menu.back')}</Link>
      <QueryState isLoading={menu.isLoading} error={menu.error} onRetry={() => void menu.refetch()} />
      {venue && (
        <>
          <h1 className="mt-2 text-2xl font-bold">{l(venue.name)}</h1>
          {!venue.isOpenNow && <p className="mt-1 rounded bg-white p-2 text-muted">{t('menu.closed')}</p>}
          {menu.data!.combos.length > 0 && (
            <section className="mt-5" aria-labelledby="combos">
              <h2 id="combos" className="mb-2 text-lg font-semibold">{t('menu.combos')}</h2>
              <ul className="grid gap-2">
                {menu.data!.combos.map((combo) => (
                  <li key={combo.id}>
                    <button
                      type="button"
                      disabled={!venue.isOpenNow}
                      onClick={() => setOpenCombo(combo)}
                      className="flex w-full items-center justify-between gap-3 rounded-xl bg-white p-3 text-left shadow-sm disabled:opacity-50"
                    >
                      <span>
                        <span className="block font-medium">{l(combo.name)}</span>
                        <span className="text-sm text-muted">{combo.slots.map((slot) => l(slot.name)).join(' + ')}</span>
                      </span>
                      <span className="shrink-0 font-semibold">{t('money', { value: fromCents(toCents(combo.price)) })}</span>
                    </button>
                  </li>
                ))}
              </ul>
            </section>
          )}
          {menu.data!.categories.map((category) => (
            <section key={category.id} className="mt-5" aria-labelledby={`cat-${category.id}`}>
              <h2 id={`cat-${category.id}`} className="mb-2 text-lg font-semibold">{l(category.name)}</h2>
              <ul className="grid gap-2">
                {category.dishes.map((dish) => (
                  <li key={dish.id}>
                    <button
                      type="button"
                      disabled={!dish.available || !venue.isOpenNow}
                      onClick={() => setOpenDish(dish)}
                      className="flex w-full items-center justify-between gap-3 rounded-xl bg-white p-3 text-left shadow-sm disabled:opacity-50"
                    >
                      <span>
                        <span className="block font-medium">{l(dish.name)}</span>
                        {dish.weight && <span className="text-sm text-muted">{dish.weight}</span>}
                      </span>
                      <span className="shrink-0 font-semibold">
                        {dish.available ? t('money', { value: fromCents(toCents(dish.price)) }) : t('menu.soldOut')}
                      </span>
                    </button>
                  </li>
                ))}
              </ul>
            </section>
          ))}
        </>
      )}
      {openDish && <DishDialog dish={openDish} venueSlug={slug} onClose={() => setOpenDish(null)} />}
      {openCombo && <ComboDialog combo={openCombo} dishes={dishById} venueSlug={slug} onClose={() => setOpenCombo(null)} />}
      <CartPanel />
      {venue && <VenueReviews venueId={venue.id} />}
    </main>
  )
}
