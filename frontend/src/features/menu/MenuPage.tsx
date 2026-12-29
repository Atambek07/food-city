import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type Schemas } from '../../api/client'
import { VenueReviews } from '../reviews/Reviews'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { useCurrentTable } from '../../stores/table'
import { CartPanel } from '../cart/CartPanel'
import { CartSide } from '../cart/CartSide'
import { ComboDialog } from './ComboDialog'
import { DishDialog } from './DishDialog'
import { fromCents, toCents } from './money'
import { Icon } from '../../components/Icon'
import { DishThumb } from '../../components/DishPhoto'

type Dish = Schemas['Dish']
type Named = { name: { kg: string; ru: string } }

/** Поиск без учёта регистра и языка: гость с KG-интерфейсом может набрать название по-русски. */
function matches(item: Named, query: string) {
  return item.name.ru.toLowerCase().includes(query) || item.name.kg.toLowerCase().includes(query)
}

/**
 * ЭТАЛОННЫЙ ЭКРАН (AT-12a): меню точки /v/{slug} → карточка блюда → корзина.
 * Новый экран делай по этому образцу: useQuery + api(), QueryState, useLocalized, t() — см. docs/features/AT-12a.
 */
export function MenuPage() {
  const table = useCurrentTable()
  const { slug = '' } = useParams()
  const { t } = useTranslation()
  const l = useLocalized()
  const [openDish, setOpenDish] = useState<Dish | null>(null)
  const [openCombo, setOpenCombo] = useState<Schemas['Combo'] | null>(null)
  const [search, setSearch] = useState('')
  const menu = useQuery({
    queryKey: ['menu', slug],
    queryFn: () => api<Schemas['Menu']>('core', `/api/venues/${encodeURIComponent(slug)}/menu`),
  })
  const venue = menu.data?.venue
  const dishById = new Map((menu.data?.categories ?? []).flatMap((c) => c.dishes.map((d) => [d.id, d] as const)))
  const query = search.trim().toLowerCase()
  // совпал раздел — показываем его целиком, иначе только найденные блюда; пустые разделы скрываем
  const categories = (menu.data?.categories ?? [])
    .map((c) => (!query || matches(c, query) ? c : { ...c, dishes: c.dishes.filter((d) => matches(d, query)) }))
    .filter((c) => c.dishes.length > 0)
  const combos = (menu.data?.combos ?? []).filter((c) => !query || matches(c, query))

  return (
    <main className="p-4 pb-28 lg:px-6 lg:pb-10" data-venue={slug}>
      {/* за столом «назад» — к столу: оттуда гость зовёт официанта; цвет ink — акцент KESE на кремовом не проходит 4.5:1 */}
      <Link to={table ? `/t/${encodeURIComponent(table.qrToken)}` : '/'} className="inline-flex min-h-11 items-center text-sm font-medium text-ink">
        ← {table ? t('menu.backToTable', { number: table.number }) : t('menu.back')}
      </Link>
      {table && <p className="mb-2 text-sm text-muted">{t('table.waiter')}</p>}
      <QueryState isLoading={menu.isLoading} error={menu.error} onRetry={() => void menu.refetch()} />
      {venue && (
        <>
          <h1 className="mt-2 text-3xl font-semibold leading-tight tracking-tight">{l(venue.name)}</h1>
          {!venue.isOpenNow && <p className="mt-2 rounded-xl bg-white p-3 text-muted">{t('menu.closed')}</p>}
          <div className="mt-4 flex items-center gap-2">
            <input
              type="search"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              aria-label={t('menu.search')}
              placeholder={t('menu.search')}
              className="field min-w-0 flex-1 lg:max-w-md"
            />
            {/* значок, а не текст: длинное «Издөөнү тазалоо» на телефоне сжимало поле */}
            {search && <button type="button" onClick={() => setSearch('')} aria-label={t('menu.clearSearch')} className="btn btn-secondary w-11 shrink-0 px-0"><Icon name="x" /></button>}
          </div>
          {/* компьютер: меню слева, корзина справа и не уезжает при прокрутке */}
          <div className={!table ? 'lg:grid lg:grid-cols-[minmax(0,1fr)_20rem] lg:items-start lg:gap-8' : undefined}>
          <div className="min-w-0">
          {categories.length > 1 && (
            <nav aria-label={t('menu.sections')} className="sticky top-14 z-10 -mx-4 mt-3 flex gap-2 overflow-x-auto bg-cream/90 px-4 py-2 backdrop-blur [scrollbar-width:none]">
              {categories.map((category) => (
                <a key={category.id} href={`#cat-${category.id}`} className="press inline-flex min-h-11 shrink-0 items-center rounded-full bg-white px-4 text-sm font-medium ring-1 ring-ink/10 hover:bg-peach">
                  {l(category.name)}
                </a>
              ))}
            </nav>
          )}
          {combos.length > 0 && (
            <section className="mt-6 scroll-mt-28" aria-labelledby="combos">
              <h2 id="combos" className="mb-2 text-lg font-semibold">{t('menu.combos')}</h2>
              <ul className="grid gap-2 lg:grid-cols-2">
                {combos.map((combo) => (
                  <li key={combo.id}>
                    <button
                      type="button"
                      disabled={!venue.isOpenNow}
                      onClick={() => setOpenCombo(combo)}
                      className="press flex min-h-16 w-full items-center justify-between gap-3 rounded-xl bg-white px-4 py-3 text-left ring-1 ring-ink/5 hover:ring-ink/15 disabled:opacity-50"
                    >
                      <span>
                        <span className="block font-medium">{l(combo.name)}</span>
                        <span className="text-sm text-muted">{combo.slots.map((slot) => l(slot.name)).join(' + ')}</span>
                      </span>
                      <span className="flex shrink-0 items-center gap-3 font-semibold tabular-nums">
                        {t('money', { value: fromCents(toCents(combo.price)) })}
                        {!table && <span aria-hidden="true" className="flex h-8 w-8 items-center justify-center rounded-full bg-accent text-cream"><Icon name="plus" size={16} /></span>}
                      </span>
                    </button>
                  </li>
                ))}
              </ul>
            </section>
          )}
          {query && categories.length === 0 && combos.length === 0 && (
            <p role="status" className="mt-6 rounded-xl bg-white p-4 text-muted">{t('menu.notFound', { query: search.trim() })}</p>
          )}
          {categories.map((category) => {
            // место под фото — только в разделах, где фото есть хотя бы у одного блюда
            const withPhotos = category.dishes.some((d) => d.imageUrl)
            return (
            <section key={category.id} id={`cat-${category.id}`} className="mt-6 scroll-mt-28" aria-labelledby={`cat-${category.id}-title`}>
              <h2 id={`cat-${category.id}-title`} className="mb-2 text-lg font-semibold">{l(category.name)}</h2>
              <ul className="grid gap-2 lg:grid-cols-2">
                {category.dishes.map((dish) => (
                  <li key={dish.id}>
                    <button
                      type="button"
                      disabled={!dish.available || !venue.isOpenNow}
                      onClick={() => setOpenDish(dish)}
                      className="press flex min-h-16 w-full items-center justify-between gap-3 rounded-xl bg-white px-4 py-3 text-left ring-1 ring-ink/5 hover:ring-ink/15 disabled:opacity-50"
                    >
                      <span className="flex min-w-0 items-center gap-3">
                        {withPhotos && <DishThumb url={dish.imageUrl} />}
                        <span>
                          <span className="block font-medium">{l(dish.name)}</span>
                          {dish.weight && <span className="text-sm text-muted tabular-nums">{dish.weight}</span>}
                        </span>
                      </span>
                      <span className="flex shrink-0 items-center gap-3 font-semibold tabular-nums">
                        {dish.available ? t('money', { value: fromCents(toCents(dish.price)) }) : t('menu.soldOut')}
                        {!table && dish.available && venue.isOpenNow && <span aria-hidden="true" className="flex h-8 w-8 items-center justify-center rounded-full bg-accent text-cream"><Icon name="plus" size={16} /></span>}
                      </span>
                    </button>
                  </li>
                ))}
              </ul>
            </section>
            )
          })}
          <VenueReviews venueId={venue.id} />
          </div>
          {!table && <CartSide className="mt-6 hidden lg:block" />}
          </div>
        </>
      )}
      {openDish && <DishDialog dish={openDish} venueSlug={slug} onClose={() => setOpenDish(null)} />}
      {openCombo && <ComboDialog combo={openCombo} dishes={dishById} venueSlug={slug} onClose={() => setOpenCombo(null)} />}
      {!table && <CartPanel />}
    </main>
  )
}
