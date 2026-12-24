import { describe, expect, it } from 'vitest'
import { bishkekIso, bishkekParts, isOpenAt, toMinutes } from './bishkekTime'

describe('bishkekTime', () => {
  it('UTC → Бишкек (+6), день недели ISO', () => {
    // 2026-12-24 20:30 UTC = 25 декабря 02:30 в Бишкеке, пятница
    expect(bishkekParts(Date.UTC(2026, 11, 24, 20, 30))).toEqual({ date: '2026-12-25', dow: 5, minutes: 150 })
    expect(bishkekIso('2026-12-25', 13 * 60 + 15)).toBe('2026-12-25T13:15:00+06:00')
  })

  it('часы работы: обычные, до полуночи и ночные', () => {
    const day = [{ dayOfWeek: 1, openTime: '10:00', closeTime: '24:00' }]
    expect(isOpenAt(day, 1, toMinutes('09:59'))).toBe(false)
    expect(isOpenAt(day, 1, toMinutes('23:59'))).toBe(true)
    const night = [{ dayOfWeek: 1, openTime: '22:00', closeTime: '02:00' }]
    expect(isOpenAt(night, 1, toMinutes('23:00'))).toBe(true)
    expect(isOpenAt(night, 2, toMinutes('01:30'))).toBe(true)
    expect(isOpenAt(night, 2, toMinutes('02:00'))).toBe(false)
    expect(isOpenAt([], 1, 600)).toBe(false)
  })
})
