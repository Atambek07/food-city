import { useTranslation } from 'react-i18next'

/** Адрес фото из API: файлы core снаружи лежат под /core (/files/… → /core/files/…). */
export function photoSrc(url: string) {
  return url.startsWith('/files/') ? '/core' + url : url
}

/** Фото-пример (сгенерированное), а не снимок настоящего блюда: core кладёт их как sample-<id>. */
export function isSamplePhoto(url: string | null | undefined) {
  return !!url && url.includes('/sample-')
}

/**
 * Лёгкая картинка для строки меню: у фото-примера рядом лежит миниатюра 128×128 (~4 КБ вместо ~40); у фото от
 * менеджера core сам делает копию шириной 200 px и отдаёт её по ?size=small (пока не готова — само фото).
 * Список в 100 блюд не забивает мобильный канал.
 */
function thumbSrc(url: string) {
  if (isSamplePhoto(url)) return photoSrc(url).replace(/(\.\w+)$/, '-t$1')
  return url.startsWith('/files/') ? photoSrc(url) + '?size=small' : url
}

/** Миниатюра в строке меню; без фото — пустое место того же размера, чтобы названия стояли ровно. */
export function DishThumb({ url }: { url?: string | null }) {
  if (!url) return <span aria-hidden="true" className="size-16 shrink-0 rounded-lg bg-ink/5" />
  const full = photoSrc(url)
  return <img src={thumbSrc(url)} alt="" loading="lazy" decoding="async" width={64} height={64}
    className="size-16 shrink-0 rounded-lg bg-ink/5 object-cover" onError={e => {
      const img = e.currentTarget
      // миниатюры нет (например, ещё не выложена) — берём полное фото, и только потом прячем
      if (img.getAttribute('src') !== full) img.src = full
      else img.style.visibility = 'hidden'
    }} />
}

/** Фото в карточке блюда, 4:3; у фото-примера — подпись, чтобы гость не принял его за снимок блюда. */
export function DishHero({ url }: { url?: string | null }) {
  const { t } = useTranslation()
  if (!url) return null
  return (
    <figure className="-mx-1 mb-3">
      <img src={photoSrc(url)} alt="" decoding="async" fetchPriority="high" className="aspect-[4/3] w-full rounded-xl bg-ink/5 object-cover"
        onError={e => { e.currentTarget.parentElement!.hidden = true }} />
      {isSamplePhoto(url) && <figcaption className="mt-1 text-xs text-muted">{t('menu.samplePhoto')}</figcaption>}
    </figure>
  )
}
