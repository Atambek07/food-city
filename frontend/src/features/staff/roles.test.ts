import { describe, expect, it } from 'vitest'
import { nextForRole } from './roles'

describe('nextForRole', () => {
  it('свой экран роли сохраняется, чужой — нет (вместо «Нет доступа» — домашний экран)', () => {
    expect(nextForRole('/waiter', 'WAITER')).toBe('/waiter')
    expect(nextForRole('/manage/menu/dishes', 'VENUE_MANAGER')).toBe('/manage/menu/dishes')
    expect(nextForRole('/admin/venues', 'WAITER')).toBeNull()
    // «Зал» (R6): админ после входа возвращается туда, а не в админку
    expect(nextForRole('/floor', 'ADMIN')).toBe('/floor')
    expect(nextForRole('/floor', 'WAITER')).toBeNull()
    expect(nextForRole('/floor', 'FLOOR_ADMIN')).toBe('/floor')
    expect(nextForRole('/admin/users', 'FLOOR_ADMIN')).toBeNull()
    expect(nextForRole('/cashierX', 'CASHIER')).toBeNull()
    expect(nextForRole(null, 'ADMIN')).toBeNull()
  })
})
