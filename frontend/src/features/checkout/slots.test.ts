import { describe, expect, it } from 'vitest'
import { preorderDays, preorderSlots } from './slots'

const venue = (open: string, close: string) => ({ id: 1, slug: 'x', name: { kg: 'x', ru: 'x' }, isPaused: false, isOpenNow: true, sortOrder: 1, ratingAvg: 0, ratingCount: 0, hours: [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, openTime: open, closeTime: close })) })

describe('слоты предзаказа', () => {
  it('сегодня — с ближайших 15 минут, завтра — с полуночи', () => {
    // 06:07 UTC = 12:07 в Бишкеке, четверг 24.12.2026
    const [today, tomorrow] = preorderDays(Date.UTC(2026, 11, 24, 6, 7))
    expect(today).toEqual({ date: '2026-12-24', dow: 4, from: 12 * 60 + 15 })
    expect(tomorrow).toEqual({ date: '2026-12-25', dow: 5, from: 0 })
  })

  it('только время, когда открыты все точки корзины', () => {
    const slots = preorderSlots({ date: '2026-12-24', dow: 4, from: 9 * 60 }, [venue('00:00', '24:00'), venue('10:00', '11:00')])
    expect(slots).toEqual([600, 615, 630, 645])
  })
})
