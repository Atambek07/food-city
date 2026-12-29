/** Стартовый экран роли после входа (ТЗ §7). */
export const ROLE_HOME: Record<string, string> = {
  COOK: '/kitchen',
  VENUE_MANAGER: '/kitchen',
  WAITER: '/waiter',
  CASHIER: '/cashier',
  ADMIN: '/admin',
  FLOOR_ADMIN: '/floor',
}

/** Куда роли можно вернуться после входа (`next`): чужой экран → домашний экран роли, а не «Нет доступа». */
export const ROLE_PATHS: Record<string, string[]> = {
  COOK: ['/kitchen', '/stop-list'],
  VENUE_MANAGER: ['/kitchen', '/stop-list', '/manage'],
  WAITER: ['/waiter'],
  CASHIER: ['/cashier'],
  ADMIN: ['/admin', '/floor', '/cashier/bookings'],
  FLOOR_ADMIN: ['/floor'],
}

export function nextForRole(next: string | null, role: string): string | null {
  return next && (ROLE_PATHS[role] ?? []).some((p) => next === p || next.startsWith(p + '/') || next.startsWith(p + '?')) ? next : null
}

export const STATIONS = ['HOT', 'COLD', 'GRILL', 'BAKERY', 'PIZZA', 'KITCHEN', 'BAR_1', 'BAR_2', 'BAR_3'] as const
export const ROLES = ['COOK', 'VENUE_MANAGER', 'WAITER', 'CASHIER', 'FLOOR_ADMIN', 'ADMIN', 'CUSTOMER'] as const
export const PAY_METHODS = ['CASH', 'CARD', 'QR'] as const

/** Заменяет элемент с тем же id или добавляет новый (события WS). */
export function upsertById<T extends { id: number }>(list: T[], item: T): T[] {
  return list.some((x) => x.id === item.id) ? list.map((x) => (x.id === item.id ? item : x)) : [...list, item]
}

/** Минут прошло с момента `iso`. */
export function minutesSince(iso: string | null | undefined, now = Date.now()): number {
  return iso ? Math.max(0, Math.floor((now - new Date(iso).getTime()) / 60_000)) : 0
}
