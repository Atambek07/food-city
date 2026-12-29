import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type Schemas } from '../../api/client'
import { QueryState } from '../../components/QueryState'
import { Sheet } from '../../components/Sheet'
import { useLocalized } from '../../components/useLocalized'
import { useMoney } from '../../components/useMoney'
import { useOnline } from '../../components/useOnline'
import { setLang } from '../../i18n'
import { photoSrc } from '../../components/DishPhoto'

type Dish = Schemas['Dish']
const control = 'min-h-12 shrink-0 rounded-full bg-white px-5 font-medium ring-1 ring-ink/10 aria-pressed:bg-brand aria-pressed:text-white aria-pressed:font-bold'
const choices = 'flex gap-3 overflow-x-auto p-1'
// Даже без сети запрос должен дойти до Service Worker при перезагрузке.
const offlineOptions = { networkMode: 'offlineFirst', refetchOnReconnect: 'always' } as const

function Fullscreen() {
  const { t } = useTranslation()
  const [active, setActive] = useState(!!document.fullscreenElement)
  const [denied, setDenied] = useState(false)
  useEffect(() => {
    const update = () => setActive(!!document.fullscreenElement)
    document.addEventListener('fullscreenchange', update)
    return () => document.removeEventListener('fullscreenchange', update)
  }, [])
  async function toggle() {
    try {
      if (document.fullscreenElement) await document.exitFullscreen()
      else await document.documentElement.requestFullscreen()
      setDenied(false)
    } catch {
      setDenied(true)
    }
  }
  return <>
    <button className={control} onClick={toggle}>{t(active ? 'tablet.exit' : 'tablet.fullscreen')}</button>
    {denied && <span role="alert">{t('tablet.denied')}</span>}
  </>
}

export function TabletPage() {
  const { t, i18n } = useTranslation()
  const l = useLocalized()
  const online = useOnline()
  const other = i18n.language === 'kg' ? 'ru' : 'kg'
  const [selected, setSelected] = useState('')
  const venues = useQuery({
    ...offlineOptions,
    queryKey: ['venues'],
    queryFn: () => api<Schemas['Venue'][]>('core', '/api/venues'),
  })
  const slug = (venues.data?.find(v => v.slug === selected) ?? venues.data?.[0])?.slug
  return (
    <main className="mx-auto min-h-dvh max-w-screen-2xl space-y-4 p-5 text-lg lg:p-8">
      <header className="flex flex-wrap items-center gap-3">
        <h1 className="mr-auto text-2xl font-bold tracking-widest text-brand">FOOD CITY</h1>
        <button className={control} onClick={() => setLang(other)}>{other.toUpperCase()}</button>
        <Fullscreen />
      </header>
      {!online && <p role="status" className="sticky top-0 z-30 rounded-xl bg-amber-100 p-3 font-semibold text-amber-950">{t('tablet.offline')}</p>}
      <QueryState kiosk isLoading={venues.isLoading} error={venues.error} onRetry={() => void venues.refetch()} />
      {venues.data?.length === 0 && <p>{t('tablet.noVenues')}</p>}
      <nav aria-label={t('tablet.venues')} className={choices}>
        {venues.data?.map(v => <button key={v.id} className={control} aria-pressed={v.slug === slug} onClick={() => setSelected(v.slug)}>
          {l(v.name)}
        </button>)}
      </nav>
      {slug && <VenueMenu key={slug} slug={slug} />}
    </main>
  )
}

function VenueMenu({ slug }: { slug: string }) {
  const { t } = useTranslation()
  const l = useLocalized()
  const [category, setCategory] = useState<number>()
  const [search, setSearch] = useState('')
  const [fresh, setFresh] = useState(false)
  const [recommended, setRecommended] = useState(false)
  const [exclude, setExclude] = useState('')
  const [openId, setOpenId] = useState<number>()
  const menu = useQuery({
    ...offlineOptions,
    queryKey: ['menu', slug],
    queryFn: () => api<Schemas['Menu']>('core', '/api/venues/' + encodeURIComponent(slug) + '/menu'),
    refetchInterval: 30_000,
  })
  const categories = menu.data?.categories ?? []
  const dishes = categories.flatMap(c => c.dishes)
  const open = dishes.find(d => d.id === openId)
  const labels = new Map<string, string>()
  for (const dish of dishes) {
    for (const label of dish.allergens ?? []) labels.set(label.toLowerCase(), label)
  }
  const term = search.trim().toLowerCase()
  const visible = dishes.filter(d =>
    (category === undefined || d.categoryId === category) &&
    (!fresh || d.isNew) && (!recommended || d.isRecommended) &&
    (!exclude || !d.allergens?.some(a => a.toLowerCase() === exclude)) &&
    [d.name.ru, d.name.kg].some(name => name.toLowerCase().includes(term)),
  )
  return <>
    <QueryState kiosk isLoading={menu.isLoading} error={menu.error} onRetry={() => void menu.refetch()} />
    {menu.data && <>
      {!menu.data.venue.isOpenNow && <p>{t('menu.closed')}</p>}
      <div className="flex flex-wrap items-center gap-3">
        <input type="search" className="min-h-12 flex-1 rounded-xl bg-white px-4 ring-1 ring-ink/10"
          aria-label={t('tablet.search')} placeholder={t('tablet.search')} value={search} onChange={e => setSearch(e.target.value)} />
        <button className={control} aria-pressed={fresh} onClick={() => setFresh(!fresh)}>{fresh && '✓ '}{t('tablet.new')}</button>
        <button className={control} aria-pressed={recommended} onClick={() => setRecommended(!recommended)}>{recommended && '✓ '}{t('tablet.recommended')}</button>
        {(labels.size > 0 || exclude) && <label>{t('tablet.without')}
          <select className="ml-2 min-h-12 max-w-56 rounded-xl bg-white px-3" value={exclude} onChange={e => setExclude(e.target.value)}>
            <option value="">{t('tablet.any')}</option>
            {exclude && !labels.has(exclude) && <option value={exclude}>{exclude}</option>}
            {[...labels].map(([key, label]) => <option key={key} value={key}>{label}</option>)}
          </select>
        </label>}
      </div>
      {exclude && <p role="status">{t('tablet.warning')}</p>}
      <nav className={choices} aria-label={t('menu.sections')}>
        <button className={control} aria-pressed={category === undefined} onClick={() => setCategory(undefined)}>{t('tablet.all')}</button>
        {categories.map(c => <button key={c.id} className={control} aria-pressed={category === c.id} onClick={() => setCategory(c.id)}>{l(c.name)}</button>)}
      </nav>
      {!visible.length && <p>{t('tablet.empty')}</p>}
      <div className="grid gap-5 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
        {visible.map(d => <button key={d.id} className="press flex flex-col overflow-hidden rounded-3xl bg-white text-left shadow-sm" onClick={() => setOpenId(d.id)}>
          <Photo dish={d} />
          <span className="flex w-full flex-1 flex-col gap-2 p-5">
            <strong className="text-xl">{l(d.name)}</strong>
            <Summary dish={d} />
          </span>
        </button>)}
      </div>
      {open && <DishDetails dish={open} onClose={() => setOpenId(undefined)} />}
    </>}
  </>
}

function Photo({ dish }: { dish: Dish }) {
  const url = dish.imageUrl
  if (!url) return null
  return <img src={photoSrc(url)} alt="" loading="lazy"
    className="aspect-video w-full object-cover" onError={e => { e.currentTarget.hidden = true }} key={url} />
}

function Summary({ dish }: { dish: Dish }) {
  const { t } = useTranslation()
  const money = useMoney()
  return <>
    {!dish.available && <strong role="status" className="text-brand">{t('menu.soldOut')}</strong>}
    <span className="mt-auto flex flex-wrap items-center justify-between gap-2">
      <strong className="text-xl text-brand">{money(dish.price)}</strong>
      <span className="text-muted">{t('staff.minutes', { n: dish.prepMinutes })}</span>
    </span>
  </>
}

function DishDetails({ dish, onClose }: { dish: Dish; onClose: () => void }) {
  const { t } = useTranslation()
  const l = useLocalized()
  const money = useMoney()
  return <Sheet titleId="tablet-dish" title={l(dish.name)} onClose={onClose}>
    <div className="space-y-3 wrap-anywhere">
      <Photo dish={dish} />
      <Summary dish={dish} />
      {dish.weight && <p>{dish.weight}</p>}
      {dish.description && <p>{l(dish.description)}</p>}
      {dish.ingredients && <section><h3 className="font-bold">{t('tablet.ingredients')}</h3>{l(dish.ingredients)}</section>}
      {!!dish.allergens?.length && <section><h3 className="font-bold">{t('tablet.allergens')}</h3>{dish.allergens.join(', ')}</section>}
      {dish.modifierGroups.map(group => <section key={group.id}>
        <h3 className="font-bold">{l(group.name)}</h3>
        <ul>{group.options.map(option => <li key={option.id} className="flex justify-between gap-3">
          {l(option.name)}
          <span>{!option.available ? t('menu.soldOut') : Number(option.priceDelta) !== 0 && money(option.priceDelta)}</span>
        </li>)}</ul>
      </section>)}
    </div>
  </Sheet>
}
