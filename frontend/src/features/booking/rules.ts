import type { Schemas } from '../../api/client'
import { bishkekParts, hhmm } from '../../components/bishkekTime'

export type Availability = Schemas['Availability']
export type Reservation = Schemas['Reservation']

/*
 * ⚠ Правила брони живут в настройках core (docs/settings.md, `booking.*`), но публичного API настроек нет:
 * гостю их не отдают. Ниже — значения по умолчанию из settings.md/эталона, только для подсказок и ограничений
 * формы; окончательно проверяет сервер (400/409). Появится публичный API — брать оттуда.
 */
/** ⚠ эталон B01: «− N +, 1–40». */
export const GUESTS_MAX = 40
/** ⚠ `booking.deposit.min_guests` = 8 (временное). */
export const DEPOSIT_MIN_GUESTS = 8
/** ⚠ `booking.duration.default/min/max` = 2 / 1 / 6 ч. */
export const DURATION_DEFAULT = 2
export const DURATIONS = [1, 2, 3, 4, 5, 6]
/** ⚠ `booking.min_advance` = 1 ч, `booking.max_advance` = 30 дней. */
export const MIN_ADVANCE_MIN = 60
export const MAX_ADVANCE_DAYS = 30
/** ⚠ `booking.deposit.refund_before` = 24 ч. */
export const REFUND_BEFORE_H = 24
/** ⚠ `booking.no_show_after` = 30 мин. */
export const NO_SHOW_AFTER_MIN = 30
/** ⚠ часы приёма броней по залу в API нет; эталон B03 — шкала 10:00–00:00, последний приход 22:00. */
export const SLOT_FROM = 10 * 60
export const SLOT_TO = 22 * 60
/** ⚠ этажи Food City из эталона B01; публичного списка залов нет — этаж стола берём из номера «этаж-номер». */
export const FLOORS = [1, 2, 3]

/** Дата YYYY-MM-DD + n дней. */
export function addDays(date: string, n: number): string {
  const d = new Date(`${date}T00:00:00Z`)
  d.setUTCDate(d.getUTCDate() + n)
  return d.toISOString().slice(0, 10)
}

/** Лента дат: сегодня + 30 дней (по Бишкеку). */
export function bookingDays(now = Date.now()): string[] {
  const today = bishkekParts(now).date
  return Array.from({ length: MAX_ADVANCE_DAYS + 1 }, (_, i) => addDays(today, i))
}

/** Слоты прихода по 30 мин; сегодня — не раньше чем через MIN_ADVANCE_MIN. */
export function timeSlots(date: string, now = Date.now()): number[] {
  const p = bishkekParts(now)
  const earliest = date === p.date ? p.minutes + MIN_ADVANCE_MIN : -1
  const slots: number[] = []
  for (let m = SLOT_FROM; m <= SLOT_TO; m += 30) if (m >= earliest) slots.push(m)
  return slots
}

/** «19:00–21:00». */
export function timeRange(start: number, hours: number): string {
  return `${hhmm(start)}–${hhmm((start + hours * 60) % 1440)}`
}

/** Этаж по номеру стола «2-05» → 2; номер не по шаблону → null. */
export function floorOf(tableNumber: string): number | null {
  const m = /^(\d+)-/.exec(tableNumber)
  return m ? Number(m[1]) : null
}

export type Place = { kind: 'table'; table: Schemas['BookableTable'] } | { kind: 'zone'; zone: Schemas['Zone'] }

/**
 * Места этажа: зоны первыми (бронь целиком), потом столы по вместимости.
 * Этаж зоны — по залу её столов из того же ответа; зал не узнали — зону показываем на любом этаже.
 */
export function placesOnFloor(av: Availability | undefined, floor: number): Place[] {
  if (!av) return []
  const hallFloor = new Map<number, number>()
  for (const t of av.tables) {
    const f = floorOf(t.number)
    if (f !== null) hallFloor.set(t.hallId, f)
  }
  const zones = av.zones.filter((z) => (hallFloor.get(z.hallId) ?? floor) === floor)
  const tables = av.tables.filter((t) => (floorOf(t.number) ?? hallFloor.get(t.hallId)) === floor).sort((a, b) => a.capacity - b.capacity)
  return [...zones.map((zone) => ({ kind: 'zone' as const, zone })), ...tables.map((table) => ({ kind: 'table' as const, table }))]
}

/** Депозит нужен для зоны или большой компании (ТЗ §6.6). Сумму считает сервер. */
export function depositNeeded(guests: number, place?: Place | null): boolean {
  return guests >= DEPOSIT_MIN_GUESTS || place?.kind === 'zone'
}

/** Бронь подтверждена, а гостей нет после начала — на сколько минут опаздывают. */
export function lateMinutes(r: Reservation, now = Date.now()): number {
  if (r.status !== 'CONFIRMED') return 0
  const late = Math.floor((now - Date.parse(r.startsAt)) / 60_000)
  return late > 0 ? late : 0
}

/** Активные брони, которые гость ещё может отменить (core `cancelReservation`). */
export const CANCELLABLE: Reservation['status'][] = ['AWAITING_DEPOSIT', 'PENDING', 'CONFIRMED']
export const FINAL: Reservation['status'][] = ['COMPLETED', 'CANCELLED', 'NO_SHOW']

/** До какого момента отмена вернёт оплаченный депозит. */
export function refundDeadline(r: Reservation): number {
  return Date.parse(r.startsAt) - REFUND_BEFORE_H * 3_600_000
}

/** «+996 *** 42» — телефон в списке кассы (целиком — в карточке заявки). */
export function maskPhone(phone: string): string {
  return `+996 *** ${phone.slice(-2)}`
}

/** Минуты от полуночи по Бишкеку для ISO-момента. */
export function minutesOf(iso: string): number {
  return bishkekParts(Date.parse(iso)).minutes
}

/** Файл .ics для «В календарь». */
export function icsFile(r: Reservation, summary: string): string {
  const stamp = (iso: string) => new Date(iso).toISOString().replace(/[-:]/g, '').replace(/\.\d{3}/, '')
  return [
    'BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//Food City//Booking//RU', 'BEGIN:VEVENT',
    `UID:${r.publicToken}@foodcity`, `DTSTAMP:${stamp(r.createdAt)}`, `DTSTART:${stamp(r.startsAt)}`, `DTEND:${stamp(r.endsAt)}`,
    `SUMMARY:${summary.replace(/[,;\\]/g, ' ')}`, 'END:VEVENT', 'END:VCALENDAR',
  ].join('\r\n')
}

/** Дата для людей на языке интерфейса: `date` — YYYY-MM-DD (полдень по Бишкеку) или ISO-момент. */
export function formatDate(date: string, lang: string, opts: Intl.DateTimeFormatOptions, kyIntl = KY_INTL): string {
  const at = new Date(date.length === 10 ? `${date}T12:00:00+06:00` : date)
  if (lang === 'kg' && !kyIntl) return kyDate(at, opts)
  return new Intl.DateTimeFormat(lang === 'kg' ? 'ky' : 'ru', { timeZone: 'Asia/Bishkek', ...opts }).format(at)
}

// десктопный Chrome собран без кыргызской локали: Intl('ky') молча отдаёт русские «вт, ср» — тогда названия из CLDR ky
const KY_INTL = Intl.DateTimeFormat.supportedLocalesOf(['ky']).length > 0
const KY_WEEKDAY = { long: ['жекшемби', 'дүйшөмбү', 'шейшемби', 'шаршемби', 'бейшемби', 'жума', 'ишемби'], short: ['жек.', 'дүй.', 'шейш.', 'шарш.', 'бейш.', 'жума', 'ишм.'] }
const KY_MONTH = { long: ['январь', 'февраль', 'март', 'апрель', 'май', 'июнь', 'июль', 'август', 'сентябрь', 'октябрь', 'ноябрь', 'декабрь'], short: ['янв.', 'фев.', 'мар.', 'апр.', 'май', 'июн.', 'июл.', 'авг.', 'сен.', 'окт.', 'ноя.', 'дек.'] }

/** Как CLDR ky: «30-декабрь, шаршемби». Поддержаны только комбинации, которые есть в интерфейсе: день недели, число, месяц. */
function kyDate(at: Date, opts: Intl.DateTimeFormatOptions): string {
  const parts = Object.fromEntries(new Intl.DateTimeFormat('en-US', { timeZone: 'Asia/Bishkek', weekday: 'short', day: 'numeric', month: 'numeric' })
    .formatToParts(at).map((p) => [p.type, p.value]))
  const weekdayIndex = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'].indexOf(parts.weekday)
  const month = opts.month ? KY_MONTH[opts.month === 'long' ? 'long' : 'short'][Number(parts.month) - 1] : ''
  const day = opts.day ? (month ? `${parts.day}-${month}` : parts.day) : ''
  const weekday = opts.weekday ? KY_WEEKDAY[opts.weekday === 'long' ? 'long' : 'short'][weekdayIndex] : ''
  return [day, weekday].filter(Boolean).join(', ')
}
