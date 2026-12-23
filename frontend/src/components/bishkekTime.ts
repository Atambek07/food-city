import type { Schemas } from '../api/client'

// shortcut: Asia/Bishkek — постоянно UTC+6 (летнего времени нет с 2005), поэтому без Intl и tz-базы; сменится зона — брать Intl.DateTimeFormat
const OFFSET_MIN = 6 * 60

export interface BishkekParts {
  /** YYYY-MM-DD */
  date: string
  /** ISO: 1 = понедельник */
  dow: number
  /** минуты от полуночи */
  minutes: number
}

/** Дата, день недели и время в Бишкеке (часы точек заданы в Asia/Bishkek, ТЗ §6.1). */
export function bishkekParts(ms = Date.now()): BishkekParts {
  const d = new Date(ms + OFFSET_MIN * 60_000)
  return { date: d.toISOString().slice(0, 10), dow: ((d.getUTCDay() + 6) % 7) + 1, minutes: d.getUTCHours() * 60 + d.getUTCMinutes() }
}

/** `HH:mm` → минуты; `24:00` → 1440. */
export function toMinutes(hhmm: string): number {
  const [h, m] = hhmm.split(':').map(Number)
  return h * 60 + m
}

export function hhmm(minutes: number): string {
  return `${String(Math.floor(minutes / 60)).padStart(2, '0')}:${String(minutes % 60).padStart(2, '0')}`
}

/** Работает ли точка в день `dow` в минуту `minutes`; ночные часы (22:00–02:00) переходят на следующий день. */
export function isOpenAt(hours: Schemas['VenueHours'][], dow: number, minutes: number): boolean {
  const prevDow = dow === 1 ? 7 : dow - 1
  return hours.some((h) => {
    const open = toMinutes(h.openTime)
    const close = toMinutes(h.closeTime)
    if (h.dayOfWeek === dow) return close > open ? minutes >= open && minutes < close : minutes >= open
    return h.dayOfWeek === prevDow && close <= open && minutes < close
  })
}

/** ISO-строка момента `date` + `minutes` по Бишкеку — для `scheduledAt`. */
export function bishkekIso(date: string, minutes: number): string {
  return `${date}T${hhmm(minutes)}:00+06:00`
}
