import type { TFunction } from 'i18next'
import { useEffect, useState } from 'react'
import { useMutation, useQueries, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, ApiError, type Schemas } from '../../api/client'
import { problemText } from '../../api/problem'
import { hhmm, toMinutes } from '../../components/bishkekTime'
import { Dialog } from '../../components/Dialog'
import { isFullPhone, PhoneField } from '../../components/PhoneField'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { decodeJwt } from '../../auth/jwt'
import { useAuth } from '../../stores/auth'
import { useCart } from '../../stores/cart'
import { cartItems } from '../cart/quote'
import {
  bookingDays, depositNeeded, DEPOSIT_MIN_GUESTS, DURATION_DEFAULT, DURATIONS, FLOORS, formatDate, GUESTS_MAX,
  placesOnFloor, REFUND_BEFORE_H, timeRange, timeSlots, type Availability, type Place,
} from './rules'

interface Draft {
  floor: number
  date: string
  time: number | null
  guests: number
  duration: number
}

const clamp = (n: number, min: number, max: number, fallback: number) => (Number.isInteger(n) && n >= min && n <= max ? n : fallback)

/** Параметры мастера живут в адресе: «Назад» браузера идёт по шагам, «Забронировать снова» передаёт прошлые значения. Контакты в адрес не попадают. */
function readDraft(params: URLSearchParams, days: string[]): Draft {
  const date = days.includes(params.get('date') ?? '') ? params.get('date')! : days[0]
  const time = params.get('time')
  const minutes = time && /^\d{2}:\d{2}$/.test(time) ? toMinutes(time) : null
  return {
    // ⚠ по умолчанию 2 этаж — как в эталоне B01 («чаще 2 и 3»)
    floor: clamp(Number(params.get('floor')), 1, FLOORS.length, 2),
    date,
    time: minutes !== null && timeSlots(date).includes(minutes) ? minutes : null,
    guests: clamp(Number(params.get('guests')), 1, GUESTS_MAX, 2),
    duration: clamp(Number(params.get('duration')), DURATIONS[0], DURATIONS.at(-1)!, DURATION_DEFAULT),
  }
}

function availabilityQuery(d: Draft) {
  return {
    queryKey: ['availability', d.date, d.time, d.duration, d.guests],
    queryFn: () => api<Availability>('core', `/api/booking/availability?date=${d.date}&time=${hhmm(d.time ?? 0)}&duration=${d.duration}&guests=${d.guests}`, { auth: false }),
    enabled: d.time !== null,
    staleTime: 30_000,
  }
}

/**
 * 409 «место заняли» (гонка двух заявок) — с альтернативами; лимит броней на телефон и прочие 409 — только текст сервера.
 * ⚠ Сейчас core отдаёт на все 409 брони `type: /problems/conflict` (ReservationTx, EXCLUDE в GlobalExceptionHandler);
 * код `/problems/place-taken` для конфликта места нужно добавить в core.yaml и бэкенд, до этого альтернатив нет.
 */
const PLACE_TAKEN = '/problems/place-taken'
const isPlaceTaken = (e: unknown) => e instanceof ApiError && e.status === 409 && e.problem.type === PLACE_TAKEN

const placeId = (p: Place) => (p.kind === 'zone' ? `z${p.zone.id}` : `t${p.table.id}`)

/**
 * Мастер брони `/booking` (ТЗ С5, эталоны V2-Book1…Book4, Book6): шаг 1 — этаж, дата, гости, время, длительность;
 * шаг 2 — свободные места этажа (список; схемы нет — в API нет координат столов), карточка места;
 * шаг 3 — контакты, еда к приходу из корзины, депозит, согласие → `POST /api/reservations`.
 */
export function BookingPage() {
  const { t } = useTranslation()
  const [params, setParams] = useSearchParams()
  const days = bookingDays()
  const draft = readDraft(params, days)
  const step = clamp(Number(params.get('step')), 1, 3, 1)
  const availability = useQuery(availabilityQuery(draft))
  const places = placesOnFloor(availability.data, draft.floor)
  const wanted = params.get('place')
  const found = places.find((p) => placeId(p) === wanted)
  // выбранное место помним, пока его id в адресе: после 409 свежий список его уже не содержит, а экран ошибки нужен
  const [kept, setKept] = useState<Place | null>(null)
  if (found && (!kept || placeId(kept) !== wanted)) setKept(found)
  const place = found ?? (kept && placeId(kept) === wanted ? kept : null)
  const [sheet, setSheet] = useState<Place | null>(null)

  /** Новый шаг — новая запись истории (браузерное «Назад» = предыдущий шаг), правка полей — замена. */
  const update = (patch: Partial<Draft> & { step?: number; place?: string | null }, push = false) =>
    setParams((prev) => {
      const next = new URLSearchParams(prev)
      for (const [k, v] of Object.entries(patch)) {
        if (v === null || v === undefined) next.delete(k)
        else next.set(k, k === 'time' ? hhmm(v as number) : String(v))
      }
      // другое время, этаж или гости — прежний выбор места уже не годится
      if (!('place' in patch) && ['floor', 'date', 'time', 'guests', 'duration'].some((k) => k in patch)) next.delete('place')
      return next
    }, { replace: !push })
  const goStep = (n: number) => update({ step: n }, true)
  // шаг 3 без выбранного места (место заняли, ссылка устарела) — назад к выбору
  const placeMissing = step === 3 && !place && availability.isSuccess
  useEffect(() => {
    if (placeMissing) update({ step: 2 })
  }, [placeMissing]) // eslint-disable-line react-hooks/exhaustive-deps -- update пересоздаётся каждый рендер

  return (
    <main className="pb-28">
      <header className="sticky top-14 z-10 grid gap-2 border-b border-st-new bg-cream/95 px-2 pb-3 pt-2 backdrop-blur">
        <div className="flex items-center gap-1">
          {step === 1
            ? <Link to="/" aria-label={t('booking.back')} className="flex h-11 w-11 items-center justify-center text-xl"><span aria-hidden="true">←</span></Link>
            : <button type="button" onClick={() => goStep(step - 1)} aria-label={t('booking.back')} className="flex h-11 w-11 items-center justify-center text-xl"><span aria-hidden="true">←</span></button>}
          <h1 className="text-xl font-semibold">{t(`booking.title${step}`)}</h1>
          <span className="ml-auto pr-2 text-sm font-semibold text-muted">{t('booking.stepOf', { step })}</span>
        </div>
        <div aria-hidden="true" className="grid grid-cols-3 gap-1 px-2">
          {[1, 2, 3].map((n) => <span key={n} className={`h-1 rounded-full ${n <= step ? 'bg-brand' : 'bg-st-new'}`} />)}
        </div>
      </header>

      {step === 1 && <WhenStep draft={draft} days={days} update={update} count={availability.data ? places.length : undefined} onNext={() => goStep(2)} />}
      {step === 2 && (
        <PlaceStep draft={draft} availability={availability} places={places} update={update} onEdit={() => goStep(1)} onPick={setSheet} />
      )}
      {step === 3 && !place && <QueryState isLoading={availability.isLoading} error={availability.error} onRetry={() => void availability.refetch()} />}
      {step === 3 && place && (
        <DetailsStep draft={draft} place={place} alternatives={places.filter((p) => placeId(p) !== wanted).slice(0, 2)} goStep={goStep} onPlace={(p) => update({ place: placeId(p) })} />
      )}
      {sheet && (
        <PlaceSheet
          place={sheet}
          draft={draft}
          onClose={() => setSheet(null)}
          onChoose={() => {
            setSheet(null)
            update({ place: placeId(sheet), step: 3 }, true)
          }}
        />
      )}
    </main>
  )
}

type Update = (patch: Partial<Draft> & { step?: number; place?: string | null }, push?: boolean) => void

function WhenStep({ draft, days, update, count, onNext }: { draft: Draft; days: string[]; update: Update; count: number | undefined; onNext: () => void }) {
  const { t, i18n } = useTranslation()
  const slots = timeSlots(draft.date)
  const [more, setMore] = useState(draft.duration > 3)
  const durations = more ? DURATIONS : DURATIONS.slice(0, 3)
  const chip = (on: boolean) => `min-h-11 rounded-full px-4 font-semibold ${on ? 'bg-brand text-cream' : 'border border-st-new bg-white'}`

  return (
    <div className="grid gap-4 p-4">
      <section aria-labelledby="b-floor" className="grid gap-2">
        <h2 id="b-floor" className="font-semibold">{t('booking.floor')}</h2>
        <div role="group" aria-labelledby="b-floor" className="grid grid-cols-3 gap-2">
          {FLOORS.map((f) => (
            <button key={f} type="button" aria-pressed={draft.floor === f} onClick={() => update({ floor: f })}
              className={`flex min-h-16 flex-col items-center justify-center rounded-2xl ${draft.floor === f ? 'bg-brand text-cream' : 'border border-st-new bg-white'}`}>
              <span className="text-base font-semibold">{t('booking.floorN', { n: f })}</span>
              <span className={`text-xs ${f === 3 && draft.floor !== f ? 'font-semibold text-st-cooking-ink' : ''}`}>{t(`booking.floorHint${f}`)}</span>
            </button>
          ))}
        </div>
      </section>

      <section aria-labelledby="b-date" className="grid gap-2">
        <h2 id="b-date" className="font-semibold">{t('booking.date')}</h2>
        <div className="-mr-4 flex gap-2 overflow-x-auto pb-1">
          {days.map((d) => (
            <button key={d} type="button" aria-pressed={draft.date === d} aria-label={formatDate(d, i18n.language, { weekday: 'long', day: 'numeric', month: 'long' })}
              onClick={() => update({ date: d, time: timeSlots(d).includes(draft.time ?? -1) ? draft.time : null })}
              className={`flex h-[4.75rem] w-14 shrink-0 flex-col items-center justify-center rounded-2xl ${draft.date === d ? 'bg-brand text-cream' : 'border border-st-new bg-white'}`}>
              <span className="text-xs font-semibold">{formatDate(d, i18n.language, { weekday: 'short' })}</span>
              <span className="text-xl font-semibold">{Number(d.slice(8))}</span>
            </button>
          ))}
        </div>
      </section>

      <section aria-labelledby="b-guests" className="flex items-center justify-between rounded-2xl bg-white px-4 py-3">
        <div className="flex flex-col">
          <span id="b-guests" className="font-semibold">{t('booking.guests')}</span>
          <span className="text-xs font-semibold text-st-cooking-ink">{t('booking.depositFrom', { n: DEPOSIT_MIN_GUESTS })}</span>
        </div>
        <div className="flex items-center gap-1.5">
          <button type="button" aria-label={t('booking.fewer')} disabled={draft.guests <= 1} onClick={() => update({ guests: draft.guests - 1 })} className="h-11 w-11 rounded-xl bg-st-new text-xl font-semibold text-brand">−</button>
          <span aria-live="polite" aria-labelledby="b-guests" className="w-8 text-center text-2xl font-semibold tabular-nums">{draft.guests}</span>
          <button type="button" aria-label={t('booking.more')} disabled={draft.guests >= GUESTS_MAX} onClick={() => update({ guests: draft.guests + 1 })} className="h-11 w-11 rounded-xl bg-st-new text-xl font-semibold text-brand">+</button>
        </div>
      </section>

      <section aria-label={t('booking.duration')} className="flex flex-wrap items-center gap-2">
        <span className="mr-1 font-semibold">{t('booking.for')}</span>
        {durations.map((h) => (
          <button key={h} type="button" aria-pressed={draft.duration === h} onClick={() => update({ duration: h })} className={chip(draft.duration === h)}>{t('booking.hours', { n: h })}</button>
        ))}
        {!more && <button type="button" onClick={() => setMore(true)} className={chip(false)}>{t('booking.moreHours')}</button>}
        {draft.time !== null && <span className="font-semibold text-brand tabular-nums">{timeRange(draft.time, draft.duration)}</span>}
      </section>

      <section aria-labelledby="b-time" className="grid gap-2">
        <h2 id="b-time" className="font-semibold">{t('booking.time')}</h2>
        {slots.length === 0 ? <p className="text-muted">{t('booking.noTimeToday')}</p> : (
          <div role="group" aria-labelledby="b-time" className="grid grid-cols-3 gap-2">
            {slots.map((m) => (
              <button key={m} type="button" aria-pressed={draft.time === m} onClick={() => update({ time: m })}
                className={`min-h-14 rounded-xl text-base font-semibold tabular-nums ${draft.time === m ? 'bg-brand text-cream' : 'border border-st-new bg-white'}`}>
                {hhmm(m)}
              </button>
            ))}
          </div>
        )}
      </section>


      <div className="fixed inset-x-0 bottom-0 z-10 mx-auto max-w-3xl bg-cream/95 p-4 backdrop-blur">
        <button type="button" disabled={draft.time === null} onClick={onNext} className="btn btn-primary min-h-14 w-full text-lg">
          {count === undefined ? t('booking.showPlaces') : t('booking.showPlacesN', { count })}
        </button>
        {draft.time === null && <p className="mt-1 text-center text-sm text-muted">{t('booking.pickTime')}</p>}
      </div>
    </div>
  )
}

/** Сводка «2 этаж · Сб 27 · 19:00–21:00 · 12» — тап возвращает на шаг 1. */
function Summary({ draft, onEdit }: { draft: Draft; onEdit: () => void }) {
  const { t, i18n } = useTranslation()
  return (
    <button type="button" onClick={onEdit} className="flex min-h-11 w-full items-center justify-between rounded-xl border border-st-new bg-white px-3 text-left font-semibold">
      <span>{t('booking.floorN', { n: draft.floor })} · {formatDate(draft.date, i18n.language, { weekday: 'short', day: 'numeric' })} · {draft.time !== null && timeRange(draft.time, draft.duration)} · {draft.guests}</span>
      <span className="text-brand">{t('booking.change')}</span>
    </button>
  )
}

function placeName(p: Place, t: TFunction, l: (x: Schemas['Zone']['name']) => string): string {
  return p.kind === 'zone' ? t('booking.zone', { name: l(p.zone.name) }) : t('booking.table', { number: p.table.number })
}

function PlaceStep({ draft, availability, places, update, onEdit, onPick }: {
  draft: Draft
  availability: { isLoading: boolean; error: unknown; refetch: () => unknown }
  places: Place[]
  update: Update
  onEdit: () => void
  onPick: (p: Place) => void
}) {
  const { t, i18n } = useTranslation()
  const l = useLocalized()
  const nearest = useNearest(draft, !availability.isLoading && !availability.error && places.length === 0)

  return (
    <div className="grid gap-3 p-4">
      <Summary draft={draft} onEdit={onEdit} />
      <QueryState isLoading={availability.isLoading} error={availability.error} onRetry={() => void availability.refetch()} />
      {!availability.isLoading && !availability.error && places.length === 0 && (
        <section role="status" className="grid gap-3 rounded-2xl bg-white p-4">
          <h2 className="text-lg font-semibold">
            {t('booking.none', { date: formatDate(draft.date, i18n.language, { weekday: 'short', day: 'numeric' }), time: hhmm(draft.time ?? 0), n: draft.guests })}
          </h2>
          {nearest.length > 0 && (
            <>
              <p className="text-muted">{t('booking.nearest')}</p>
              <div className="flex gap-2">
                {nearest.map((m) => <button key={m} type="button" onClick={() => update({ time: m })} className="btn btn-primary flex-1 tabular-nums">{hhmm(m)}</button>)}
              </div>
            </>
          )}
          <button type="button" onClick={onEdit} className="btn btn-secondary">{t('booking.changeGuests')}</button>
        </section>
      )}
      <ul className="grid gap-2">
        {places.map((p) => (
          <li key={placeId(p)}>
            <button type="button" onClick={() => onPick(p)} className="flex min-h-16 w-full items-center justify-between gap-3 rounded-2xl border-2 border-brand bg-white px-4 text-left">
              <span className="flex flex-col">
                <span className="text-lg font-semibold">{placeName(p, t, l)}</span>
                <span className="text-sm text-muted">
                  {p.kind === 'zone' ? t('booking.zoneCapacity', { n: p.zone.capacity }) : t('booking.upTo', { n: p.table.capacity })}
                </span>
              </span>
              <span aria-hidden="true" className="text-brand">›</span>
            </button>
          </li>
        ))}
      </ul>
    </div>
  )
}

/** Нет мест — два ближайших свободных времени того же дня (эталон B06). */
function useNearest(draft: Draft, enabled: boolean): number[] {
  const candidates = enabled && draft.time !== null
    ? timeSlots(draft.date).filter((m) => m !== draft.time).sort((a, b) => Math.abs(a - draft.time!) - Math.abs(b - draft.time!)).slice(0, 4)
    : []
  const results = useQueries({ queries: candidates.map((m) => availabilityQuery({ ...draft, time: m })) })
  return candidates.filter((_, i) => placesOnFloor(results[i]?.data, draft.floor).length > 0).slice(0, 2).sort((a, b) => a - b)
}

function DepositNote({ full }: { full?: boolean }) {
  const { t } = useTranslation()
  return (
    <p className="rounded-xl bg-peach p-3 text-sm leading-snug text-brand-dark">
      <b>{t('booking.deposit')}</b> {t(full ? 'booking.depositRulesFull' : 'booking.depositRules', { h: REFUND_BEFORE_H })}
    </p>
  )
}

/** Карточка места — лист снизу (эталон B03). Фото, признаки и шкалы дня в API нет. */
function PlaceSheet({ place, draft, onClose, onChoose }: { place: Place; draft: Draft; onClose: () => void; onChoose: () => void }) {
  const { t, i18n } = useTranslation()
  const l = useLocalized()
  return (
    <Dialog title={placeName(place, t, l)} onClose={onClose}>
      <div className="grid gap-3">
        <p className="text-muted">
          {place.kind === 'zone'
            ? t('booking.zoneWhole', { n: place.zone.capacity, tables: place.zone.tableIds.length })
            : t('booking.upTo', { n: place.table.capacity })}
        </p>
        <p className="flex justify-between rounded-2xl bg-cream p-3 text-sm font-semibold">
          <span>{formatDate(draft.date, i18n.language, { weekday: 'long', day: 'numeric', month: 'long' })}</span>
          <span className="text-brand">{draft.time !== null && timeRange(draft.time, draft.duration)}</span>
        </p>
        {depositNeeded(draft.guests, place) && <DepositNote />}
        <button type="button" onClick={onChoose} className="btn btn-primary min-h-14 text-lg">{t('booking.choose')}</button>
      </div>
    </Dialog>
  )
}

function DetailsStep({ draft, place, alternatives, goStep, onPlace }: { draft: Draft; place: Place; alternatives: Place[]; goStep: (n: number) => void; onPlace: (p: Place) => void }) {
  const { t, i18n } = useTranslation()
  const l = useLocalized()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  // кассир («Бронь по телефону») бронирует за гостя: без /api/me и без своего JWT, иначе бронь привязалась бы к нему
  const role = useAuth((s) => decodeJwt(s.accessToken)?.role)
  const customer = role === 'CUSTOMER'
  const canPreorder = role === 'CASHIER' || role === 'WAITER' || role === 'ADMIN'
  const { lines, clear } = useCart()
  const [contact, setContact] = useState({ name: '', phone: '+996', occasion: '', comment: '' })
  const [withFood, setWithFood] = useState(true)
  const [payment, setPayment] = useState<'ONLINE' | 'CASH'>('CASH')
  const [consent, setConsent] = useState(false)
  const me = useQuery({ queryKey: ['me'], queryFn: () => api<Schemas['User']>('core', '/api/me'), enabled: customer })
  useEffect(() => {
    if (me.data) setContact((c) => ({ ...c, name: c.name || me.data.name, phone: isFullPhone(c.phone) ? c.phone : me.data.phone }))
  }, [me.data])
  const deposit = depositNeeded(draft.guests, place)
  const food = canPreorder && withFood && lines.length > 0

  const submit = useMutation({
    mutationFn: () => api<Schemas['Reservation']>('core', '/api/reservations', {
      method: 'POST',
      auth: customer,
      body: JSON.stringify({
        date: draft.date,
        time: hhmm(draft.time ?? 0),
        durationHours: draft.duration,
        guests: draft.guests,
        occasion: contact.occasion.trim() || null,
        name: contact.name.trim(),
        phone: contact.phone,
        comment: contact.comment.trim() || null,
        tableId: place.kind === 'table' ? place.table.id : null,
        zoneId: place.kind === 'zone' ? place.zone.id : null,
        lang: i18n.language === 'kg' ? 'kg' : 'ru',
        preorder: food ? { items: cartItems(lines), paymentMethod: payment } : null,
        consent: true,
      } satisfies Schemas['ReservationRequest']),
    }),
    onSuccess: (r) => {
      if (food) clear()
      const token = encodeURIComponent(r.publicToken)
      // replace: «Назад» с оплаты или брони не возвращает в мастер (повторная заявка)
      navigate(r.deposit?.status === 'UNPAID' ? `/pay/${r.deposit.paymentId}?token=${token}&kind=reservation` : `/b/${token}`, { replace: true })
    },
    // место заняли за это время — свежие свободные места для «Похожие свободные»
    onError: (e) => {
      if (isPlaceTaken(e)) void queryClient.invalidateQueries({ queryKey: ['availability'] })
    },
  })
  const conflict = isPlaceTaken(submit.error)
  const set = (patch: Partial<typeof contact>) => setContact((c) => ({ ...c, ...patch }))
  const row = (k: string, v: string, n: number) => (
    <button type="button" onClick={() => goStep(n)} className="flex min-h-12 w-full items-center gap-3 border-b border-cream px-4 text-left last:border-0">
      <span className="w-20 text-sm text-muted">{k}</span>
      <span className="flex-1 font-semibold">{v}</span>
      <span aria-hidden="true" className="text-muted">›</span>
    </button>
  )

  return (
    <form
      className="grid gap-3 p-4"
      onSubmit={(e) => {
        e.preventDefault()
        if (consent && !submit.isPending) submit.mutate()
      }}
    >
      <section aria-label={t('booking.yours')} className="overflow-hidden rounded-2xl bg-white">
        {row(t('booking.when'), `${formatDate(draft.date, i18n.language, { weekday: 'short', day: 'numeric', month: 'short' })} · ${timeRange(draft.time ?? 0, draft.duration)}`, 1)}
        {row(t('booking.guests'), String(draft.guests), 1)}
        {row(t('booking.place'), `${placeName(place, t, l)} · ${t('booking.floorN', { n: draft.floor })}`, 2)}
      </section>

      <label className="block font-medium">{t('form.name')}
        <input value={contact.name} onChange={(e) => set({ name: e.target.value })} required maxLength={100} autoComplete="name" className="field mt-1" />
      </label>
      <PhoneField value={contact.phone} onChange={(phone) => set({ phone })} />
      <label className="block font-medium">{t('booking.occasion')}
        <input value={contact.occasion} onChange={(e) => set({ occasion: e.target.value })} maxLength={100} className="field mt-1" />
      </label>
      <label className="block font-medium">{t('booking.wishes')}
        <input value={contact.comment} onChange={(e) => set({ comment: e.target.value })} maxLength={500} placeholder={t('booking.wishesHint')} className="field mt-1" />
      </label>

      {canPreorder && (lines.length === 0 ? (
        <Link to="/" className="flex min-h-14 items-center justify-between rounded-2xl border border-dashed border-muted/40 bg-white px-4">
          <span className="flex flex-col">
            <span className="font-semibold">{t('booking.food')}</span>
            <span className="text-xs text-muted">{t('booking.foodHint', { time: hhmm(draft.time ?? 0) })}</span>
          </span>
          <span className="font-semibold text-brand">{t('booking.foodChoose')}</span>
        </Link>
      ) : (
        <fieldset className="grid gap-2 rounded-2xl bg-white p-4">
          <legend className="float-left font-semibold">{t('booking.food')}</legend>
          <label className="clear-both flex min-h-11 items-center gap-3">
            <input type="checkbox" checked={withFood} onChange={(e) => setWithFood(e.target.checked)} className="h-5 w-5 accent-brand" />
            <span>{t('booking.foodFromCart', { n: lines.reduce((s, x) => s + x.qty, 0), time: hhmm(draft.time ?? 0) })}</span>
          </label>
          {withFood && (['CASH', 'ONLINE'] as const).map((m) => (
            <label key={m} className="flex min-h-11 items-center gap-3 pl-8">
              <input type="radio" name="food-pay" checked={payment === m} onChange={() => setPayment(m)} className="h-5 w-5 accent-brand" />
              <span>{t(m === 'ONLINE' ? 'booking.foodPayOnline' : 'booking.foodPayCash')}</span>
            </label>
          ))}
          <Link to="/cart" className="inline-flex min-h-11 items-center font-semibold text-brand underline">{t('booking.foodEdit')}</Link>
        </fieldset>
      ))}

      {deposit && <DepositNote full />}

      <div className="grid gap-2 rounded-2xl bg-white p-4">
        <label className="flex min-h-11 items-start gap-3 font-medium">
          <input type="checkbox" checked={consent} onChange={(e) => setConsent(e.target.checked)} required className="mt-1 h-6 w-6 shrink-0 accent-brand" />
          <span>{t('consent.label')}</span>
        </label>
        <Link to="/privacy" className="ml-9 inline-flex min-h-11 items-center font-semibold text-brand underline">{t('consent.policy')}</Link>
      </div>

      {submit.error && (
        <section role="alert" className="grid gap-2 rounded-2xl bg-st-cancel p-4 text-st-cancel-ink">
          {conflict && <h2 className="text-lg font-semibold">{t('booking.taken', { place: placeName(place, t, l) })}</h2>}
          <p>{problemText(submit.error, t)}</p>
          {conflict && alternatives.length > 0 && (
            <>
              <p className="font-semibold">{t('booking.similar')}</p>
              <div className="flex flex-wrap gap-2">
                {alternatives.map((p) => (
                  <button key={placeId(p)} type="button" onClick={() => { submit.reset(); onPlace(p) }} className="btn bg-white text-ink">
                    {placeName(p, t, l)} · {t('booking.upTo', { n: p.kind === 'zone' ? p.zone.capacity : p.table.capacity })}
                  </button>
                ))}
              </div>
            </>
          )}
          {conflict && <button type="button" onClick={() => goStep(2)} className="btn bg-white text-ink">{t('booking.otherPlace')}</button>}
        </section>
      )}

      <div className="fixed inset-x-0 bottom-0 z-10 mx-auto max-w-3xl bg-cream/95 p-4 backdrop-blur">
        {!consent && <p className="mb-1 text-center text-sm text-muted">{t('consent.required')}</p>}
        <button type="submit" disabled={!consent || submit.isPending} className="btn btn-primary min-h-14 w-full text-lg">
          {submit.isPending ? t('checkout.sending') : t(deposit ? 'booking.submitDeposit' : 'booking.submit')}
        </button>
      </div>
    </form>
  )
}
