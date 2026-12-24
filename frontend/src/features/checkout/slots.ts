import type { Schemas } from '../../api/client'
import { bishkekParts, isOpenAt } from '../../components/bishkekTime'

export interface Day {
  date: string
  dow: number
  /** с какой минуты дня можно выбрать время */
  from: number
}

/** Сегодня (с ближайших 15 минут) и завтра — дни предзаказа (дизайн V2-CheckoutPreorder). */
export function preorderDays(now = Date.now()): Day[] {
  const today = bishkekParts(now)
  const tomorrow = bishkekParts(now + 24 * 60 * 60 * 1000)
  return [
    { date: today.date, dow: today.dow, from: Math.ceil((today.minutes + 1) / 15) * 15 },
    { date: tomorrow.date, dow: tomorrow.dow, from: 0 },
  ]
}

/** Слоты по 15 минут, когда открыты ВСЕ точки корзины (недоступные скрыты, а не серые). Минимальный запас до кухни проверяет сервер. */
export function preorderSlots(day: Day, venues: Schemas['Venue'][]): number[] {
  const slots: number[] = []
  for (let m = day.from; m < 24 * 60; m += 15) {
    if (venues.every((v) => isOpenAt(v.hours, day.dow, m))) slots.push(m)
  }
  return slots
}
