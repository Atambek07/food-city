import { useTranslation } from 'react-i18next'

/** Адрес фото из API: файлы core снаружи лежат под /core (/files/… → /core/files/…). */
export function photoSrc(url: string) {
  return url.startsWith('/files/') ? '/core' + url : url
}

/** Фото-пример (сгенерированное), а не снимок настоящего блюда: core кладёт их как sample-<id>. */
export function isSamplePhoto(url: string | null | undefined) {
  return !!url && url.includes('/sample-')
}

/** Миниатюра в строке меню; без фото — пустое место того же размера, чтобы названия стояли ровно. */
export function DishThumb({ url }: { url?: string | null }) {
  if (!url) return <span aria-hidden="true" className="size-16 shrink-0 rounded-lg bg-ink/5" />
  return <img src={photoSrc(url)} alt="" loading="lazy" decoding="async" width={64} height={64}
    className="size-16 shrink-0 rounded-lg bg-ink/5 object-cover" onError={e => { e.currentTarget.style.visibility = 'hidden' }} />
}

/** Фото в карточке блюда, 4:3; у фото-примера — подпись, чтобы гость не принял его за снимок блюда. */
export function DishHero({ url }: { url?: string | null }) {
  const { t } = useTranslation()
  if (!url) return null
  return (
    <figure className="-mx-1 mb-3">
      <img src={photoSrc(url)} alt="" decoding="async" className="aspect-[4/3] w-full rounded-xl bg-ink/5 object-cover"
        onError={e => { e.currentTarget.parentElement!.hidden = true }} />
      {isSamplePhoto(url) && <figcaption className="mt-1 text-xs text-muted">{t('menu.samplePhoto')}</figcaption>}
    </figure>
  )
}
