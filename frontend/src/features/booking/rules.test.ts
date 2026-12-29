import { describe, expect, it } from 'vitest'
import { addDays, bookingDays, depositNeeded, floorOf, formatDate, icsFile, lateMinutes, maskPhone, placesOnFloor, timeRange, timeSlots, type Availability, type Reservation } from './rules'

// 2026-12-24 15:10 по Бишкеку
const NOW = Date.parse('2026-12-24T15:10:00+06:00')
const table = (id: number, hallId: number, number: string, capacity: number) => ({ id, hallId, number, capacity })
const zone = (id: number, hallId: number, ru: string) => ({ id, hallId, name: { kg: ru, ru }, capacity: 14, tableIds: [] })
const res = (patch: Partial<Reservation>): Reservation => ({
  id: 1, publicToken: 'tok', hallId: 2, startsAt: '2026-12-24T15:00:00+06:00', endsAt: '2026-12-24T17:00:00+06:00', guests: 4,
  name: 'Айбек', phone: '+996700123456', status: 'CONFIRMED', createdAt: '2026-12-20T10:00:00+06:00', version: 0, ...patch,
} as Reservation)

describe('booking rules', () => {
  it('лента дат: сегодня + 30 дней, переход через год', () => {
    const days = bookingDays(NOW)
    expect(days).toHaveLength(31)
    expect(days[0]).toBe('2026-12-24')
    expect(days[8]).toBe('2027-01-01')
    expect(addDays('2027-02-28', 1)).toBe('2027-03-01')
  })

  it('слоты по 30 мин; сегодня — не раньше чем через час', () => {
    expect(timeSlots('2026-12-24', NOW)[0]).toBe(16 * 60 + 30)
    expect(timeSlots('2026-12-25', NOW)[0]).toBe(10 * 60)
    expect(timeSlots('2026-12-25', NOW).at(-1)).toBe(22 * 60)
    expect(timeRange(23 * 60, 2)).toBe('23:00–01:00')
  })

  it('этаж по номеру стола; зоны первыми, этаж зоны — по залу её столов', () => {
    expect(floorOf('2-05')).toBe(2)
    expect(floorOf('A5')).toBeNull()
    const av: Availability = {
      startsAt: '', endsAt: '',
      tables: [table(1, 20, '2-08', 12), table(2, 20, '2-03', 6), table(3, 30, '3-04', 6)],
      zones: [zone(7, 20, 'Юрта'), zone(8, 30, 'Семейная'), zone(9, 99, 'Без столов')],
    }
    const floor2 = placesOnFloor(av, 2).map((p) => (p.kind === 'zone' ? p.zone.name.ru : p.table.number))
    expect(floor2).toEqual(['Юрта', 'Без столов', '2-03', '2-08'])
    expect(placesOnFloor(av, 3).map((p) => (p.kind === 'zone' ? p.zone.id : p.table.id))).toEqual([8, 9, 3])
  })

  it('депозит: зона или от 8 гостей', () => {
    expect(depositNeeded(7)).toBe(false)
    expect(depositNeeded(8)).toBe(true)
    expect(depositNeeded(2, { kind: 'zone', zone: zone(1, 1, 'Юрта') })).toBe(true)
  })

  it('опоздание — только у подтверждённой после начала', () => {
    expect(lateMinutes(res({}), NOW)).toBe(10)
    expect(lateMinutes(res({ status: 'PENDING' }), NOW)).toBe(0)
    expect(lateMinutes(res({ startsAt: '2026-12-24T16:00:00+06:00' }), NOW)).toBe(0)
  })

  it('маска телефона и .ics в UTC', () => {
    expect(maskPhone('+996555123417')).toBe('+996 *** 17')
    const ics = icsFile(res({}), 'Food City, бронь')
    expect(ics).toContain('DTSTART:20261224T090000Z')
    expect(ics).toContain('SUMMARY:Food City  бронь')
  })
})

describe('formatDate без кыргызской локали в браузере', () => {
  it('KG — названия из CLDR ky, а не русские «ср»', () => {
    expect(formatDate('2026-12-30', 'kg', { weekday: 'short' }, false)).toBe('шарш.')
    expect(formatDate('2026-12-30', 'kg', { weekday: 'long', day: 'numeric', month: 'long' }, false)).toBe('30-декабрь, шаршемби')
    expect(formatDate('2026-12-31T23:30:00+06:00', 'kg', { day: 'numeric', month: 'short' }, false)).toBe('31-дек.')
  })
})
