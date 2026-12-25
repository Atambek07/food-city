import { create, type StateCreator } from 'zustand'
import { persist } from 'zustand/middleware'

export interface CartLine {
  /** Блюдо + набор вариантов: одинаковые позиции складываются в одну строку. */
  key: string
  venueSlug: string
  dishId: number
  name: { kg: string; ru: string }
  optionIds: number[]
  optionNames: { kg: string; ru: string }[]
  /** Цена одной штуки с вариантами, тыйыны — только для показа. */
  unitCents: number
  qty: number
  /** Комбо (AT-14a): id комбо и выбор по слотам; `dishId` — блюдо первого слота, `name` — название комбо. */
  comboId?: number
  comboItems?: { dishId: number; optionIds: number[] }[]
}

export interface CartState {
  lines: CartLine[]
  add: (line: Omit<CartLine, 'key' | 'qty'>) => void
  setQty: (key: string, qty: number) => void
  clear: () => void
}

export function lineKey(dishId: number, optionIds: number[]): string {
  return `${dishId}:${[...optionIds].sort((a, b) => a - b).join(',')}`
}

/** Ключ строки: одинаковое блюдо с теми же вариантами (или комбо с тем же выбором) складывается в одну строку. */
export function keyOf(line: Pick<CartLine, 'dishId' | 'optionIds' | 'comboId' | 'comboItems'>): string {
  if (line.comboId == null) return lineKey(line.dishId, line.optionIds)
  return `combo${line.comboId}|${(line.comboItems ?? []).map((c) => lineKey(c.dishId, c.optionIds)).join('|')}`
}

const cartState: StateCreator<CartState> = (set) => ({
      lines: [],
      add: (line) =>
        set((state) => {
          const key = keyOf(line)
          const existing = state.lines.find((l) => l.key === key)
          if (existing) {
            return { lines: state.lines.map((l) => (l.key === key ? { ...l, qty: l.qty + 1 } : l)) }
          }
          return { lines: [...state.lines, { ...line, key, qty: 1 }] }
        }),
      setQty: (key, qty) =>
        set((state) => ({
          lines: qty <= 0 ? state.lines.filter((l) => l.key !== key) : state.lines.map((l) => (l.key === key ? { ...l, qty } : l)),
        })),
      clear: () => set({ lines: [] }),
})

/** Корзина гостя в localStorage: одна на все точки фуд-холла (ТЗ С1 — заказ из нескольких точек). */
export const useCart = create<CartState>()(persist(cartState, { name: 'fc-cart' }))

/** Заказ за гостя у сотрудника (AT-13a): та же логика, только в памяти — не смешивается с корзиной гостя. */
export const useStaffCart = create<CartState>()(cartState)

export function cartTotalCents(lines: CartLine[]): number {
  return lines.reduce((sum, l) => sum + l.unitCents * l.qty, 0)
}

/**
 * Вернуть строки в корзину гостя (отмена удаления, корзина после отказа оплаты): такая же позиция складывается по `key`,
 * новая встаёт на место `index` (по умолчанию — в конец).
 */
export function restoreLines(extra: CartLine[], index?: number): void {
  useCart.setState((state) => {
    const lines = [...state.lines]
    let pos = index ?? lines.length
    for (const line of extra) {
      const same = lines.findIndex((l) => l.key === line.key)
      if (same >= 0) lines[same] = { ...lines[same], qty: lines[same].qty + line.qty }
      else lines.splice(pos++, 0, line)
    }
    return { lines }
  })
}
