/** Стартовый экран роли после входа (ТЗ §7). */
export const ROLE_HOME: Record<string, string> = {
  COOK: '/kitchen',
  VENUE_MANAGER: '/kitchen',
  WAITER: '/waiter',
  CASHIER: '/cashier',
  ADMIN: '/admin',
}

export const STATIONS = ['HOT', 'COLD', 'GRILL', 'BAKERY', 'PIZZA', 'KITCHEN', 'BAR_1', 'BAR_2', 'BAR_3'] as const
export const ROLES = ['COOK', 'VENUE_MANAGER', 'WAITER', 'CASHIER', 'ADMIN', 'CUSTOMER'] as const
export const PAY_METHODS = ['CASH', 'CARD', 'QR'] as const

/** Заменяет элемент с тем же id или добавляет новый (события WS). */
export function upsertById<T extends { id: number }>(list: T[], item: T): T[] {
  return list.some((x) => x.id === item.id) ? list.map((x) => (x.id === item.id ? item : x)) : [...list, item]
}

/** Минут прошло с момента `iso`. */
export function minutesSince(iso: string | null | undefined, now = Date.now()): number {
  return iso ? Math.max(0, Math.floor((now - new Date(iso).getTime()) / 60_000)) : 0
}
