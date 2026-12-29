import { useState, type ReactNode } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, ApiError, type OrderSchemas, type Schemas } from '../../api/client'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { StaffShell } from '../staff/StaffShell'
import { problemText } from '../../api/problem'

/** Отзыв (схема Review); `hidden` приходит админу и менеджеру. ТЗ §6.10, AT-14b-reviews. */
export type Review = OrderSchemas['Review'] & { hidden?: boolean }

const stars = (n: number) => '★'.repeat(n) + '☆'.repeat(5 - n)

function ReviewCard({ review, children }: { review: Review; children?: ReactNode }) {
  const { t } = useTranslation()
  return (
    <li className={`rounded-2xl bg-white p-4 ${review.hidden ? 'opacity-60' : ''}`}>
      <p className="flex justify-between gap-2">
        <span aria-label={t('reviews.stars', { n: review.stars })} className="text-lg text-brand">{stars(review.stars)}</span>
        <span className="text-sm text-muted">{new Date(review.createdAt).toLocaleDateString()}</span>
      </p>
      {review.text && <p className="mt-1">{review.text}</p>}
      {review.reply && <p className="mt-2 rounded-xl bg-cream p-2 text-sm"><b>{t('reviews.reply')}:</b> {review.reply}</p>}
      {review.hidden && <p className="mt-1 text-sm text-muted">{t('reviews.hiddenLabel')}</p>}
      {children}
    </li>
  )
}

/** Клиент оценивает подзаказ завершённого заказа (кабинет /me): звёзды 1–5 и текст. */
export function ReviewForm({ venueOrder }: { venueOrder: OrderSchemas['VenueOrder'] }) {
  const { t } = useTranslation()
  const l = useLocalized()
  const [open, setOpen] = useState(false)
  const [value, setValue] = useState(0)
  const [text, setText] = useState('')
  const send = useMutation({
    mutationFn: () => api<Review>('order', '/api/reviews', {
      method: 'POST',
      body: JSON.stringify({ venueOrderId: venueOrder.id, stars: value, text: text.trim() || null }),
    }),
  })
  const already = send.error instanceof ApiError && send.error.status === 409
  if (send.isSuccess || already) return <p role="status" className="text-sm text-muted">{t(already ? 'reviews.already' : 'reviews.thanks')}</p>
  if (!open) {
    return <button type="button" onClick={() => setOpen(true)} className="btn text-brand underline">{t('reviews.rate', { venue: l(venueOrder.venueName) })}</button>
  }
  return (
    <form
      aria-label={t('reviews.rate', { venue: l(venueOrder.venueName) })}
      className="grid gap-2 rounded-xl bg-cream p-3"
      onSubmit={(e) => {
        e.preventDefault()
        send.mutate()
      }}
    >
      <fieldset className="flex gap-1">
        <legend className="sr-only">{t('reviews.starsLegend')}</legend>
        {[1, 2, 3, 4, 5].map((n) => (
          <button key={n} type="button" aria-pressed={value === n} aria-label={t('reviews.stars', { n })} onClick={() => setValue(n)}
            className={`min-h-11 min-w-11 text-2xl ${n <= value ? 'text-brand' : 'text-muted'}`}>★</button>
        ))}
      </fieldset>
      <label className="font-medium">{t('reviews.text')}
        <textarea value={text} onChange={(e) => setText(e.target.value)} maxLength={1000} rows={3} className="field mt-1" />
      </label>
      {send.error && !already && <p role="alert" className="text-st-cancel-ink">{problemText(send.error, t)}</p>}
      <button type="submit" disabled={value === 0 || send.isPending} className="btn btn-primary">{t('reviews.send')}</button>
    </form>
  )
}

/** Отзывы точки в меню (ТЗ §6.10): без скрытых, с ответом менеджера. Нет отзывов — блока нет. */
export function VenueReviews({ venueId }: { venueId: number }) {
  const { t } = useTranslation()
  const list = useQuery({
    queryKey: ['reviews', venueId],
    queryFn: () => api<Review[]>('order', `/api/reviews?venueId=${venueId}`, { auth: false }),
  })
  if (!list.data?.length) return null
  return (
    <section aria-labelledby="venue-reviews" className="mt-6">
      <h2 id="venue-reviews" className="mb-2 text-xl font-semibold">{t('reviews.title')}</h2>
      <ul className="grid gap-2">{list.data.slice(0, 10).map((r) => <ReviewCard key={r.id} review={r} />)}</ul>
    </section>
  )
}

/** Менеджер точки /manage/reviews: отзывы своей точки и ответ на каждый. */
export function ManageReviewsPage({ tabs }: { tabs: ReactNode }) {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const [drafts, setDrafts] = useState<Record<number, string>>({})
  const list = useQuery({ queryKey: ['manage-reviews'], queryFn: () => api<Review[]>('order', '/api/manage/reviews') })
  const reply = useMutation({
    mutationFn: ({ id, text }: { id: number; text: string }) =>
      api<Review>('order', `/api/manage/reviews/${id}/reply`, { method: 'PUT', body: JSON.stringify({ reply: text }) }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['manage-reviews'] }),
  })
  return (
    <StaffShell title={t('reviews.title')} actions={tabs}>
      <div className="p-4 lg:p-8">
        <h2 className="mb-4 text-2xl font-semibold">{t('reviews.title')}</h2>
        <QueryState isLoading={list.isLoading} error={list.error} onRetry={() => void list.refetch()} />
        {reply.error && <p role="alert" className="mb-3 rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(reply.error, t)}</p>}
        {list.data?.length === 0 && <p className="text-muted">{t('reviews.none')}</p>}
        <ul className="grid gap-3">
          {list.data?.map((r) => (
            <ReviewCard key={r.id} review={r}>
              <form
                className="mt-2 flex flex-wrap gap-2"
                onSubmit={(e) => {
                  e.preventDefault()
                  reply.mutate({ id: r.id, text: drafts[r.id] ?? r.reply ?? '' })
                }}
              >
                <label className="min-w-0 flex-1 font-medium">{t('reviews.reply')}
                  <input value={drafts[r.id] ?? r.reply ?? ''} onChange={(e) => setDrafts({ ...drafts, [r.id]: e.target.value })}
                    maxLength={1000} required className="field mt-1" />
                </label>
                <button type="submit" disabled={reply.isPending} className="btn btn-primary self-end">{t('reviews.sendReply')}</button>
              </form>
            </ReviewCard>
          ))}
        </ul>
      </div>
    </StaffShell>
  )
}

/** Админка «Отзывы»: точка, все отзывы со скрытыми, скрыть/показать. */
export function AdminReviewsSection() {
  const { t } = useTranslation()
  const l = useLocalized()
  const queryClient = useQueryClient()
  const venues = useQuery({ queryKey: ['admin', '/api/admin/venues', ''], queryFn: () => api<Schemas['Venue'][]>('core', '/api/admin/venues') })
  const [venueId, setVenueId] = useState('')
  const current = venueId || String(venues.data?.[0]?.id ?? '')
  const list = useQuery({
    queryKey: ['admin-reviews', current],
    queryFn: () => api<Review[]>('order', `/api/admin/reviews?venueId=${current}`),
    enabled: !!current,
  })
  const hide = useMutation({
    mutationFn: ({ id, hidden }: { id: number; hidden: boolean }) =>
      api<Review>('order', `/api/admin/reviews/${id}/hidden`, { method: 'PATCH', body: JSON.stringify({ hidden }) }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['admin-reviews'] }),
  })
  return (
    <section aria-labelledby="admin-section">
      <div className="mb-4 flex flex-wrap items-end gap-3">
        <h2 id="admin-section" className="mr-auto text-2xl font-semibold">{t('reviews.title')}</h2>
        <label className="font-medium">{t('admin.venue')}
          <select value={current} onChange={(e) => setVenueId(e.target.value)} className="field mt-1">
            {venues.data?.map((v) => <option key={v.id} value={v.id}>{l(v.name)}</option>)}
          </select>
        </label>
      </div>
      <QueryState isLoading={list.isLoading} error={list.error ?? hide.error} onRetry={() => void list.refetch()} />
      {list.data?.length === 0 && <p className="text-muted">{t('reviews.none')}</p>}
      <ul className="grid gap-3">
        {list.data?.map((r) => (
          <ReviewCard key={r.id} review={r}>
            <button type="button" disabled={hide.isPending} onClick={() => hide.mutate({ id: r.id, hidden: !r.hidden })} className="btn btn-secondary mt-2">
              {t(r.hidden ? 'reviews.show' : 'reviews.hide')}
            </button>
          </ReviewCard>
        ))}
      </ul>
    </section>
  )
}
