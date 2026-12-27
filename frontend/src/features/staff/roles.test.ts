import { describe, expect, it } from 'vitest'
import { nextForRole } from './roles'

describe('nextForRole', () => {
  it('свой экран роли сохраняется, чужой — нет (вместо «Нет доступа» — домашний экран)', () => {
    expect(nextForRole('/waiter', 'WAITER')).toBe('/waiter')
    expect(nextForRole('/manage/menu/dishes', 'VENUE_MANAGER')).toBe('/manage/menu/dishes')
    expect(nextForRole('/admin/venues', 'WAITER')).toBeNull()
    expect(nextForRole('/cashierX', 'CASHIER')).toBeNull()
    expect(nextForRole(null, 'ADMIN')).toBeNull()
  })
})
