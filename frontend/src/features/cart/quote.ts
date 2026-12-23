import type { OrderSchemas } from '../../api/client'
import type { CartLine } from '../../stores/cart'

/** Позиции корзины для quote и заказа: цены не передаём — их считает сервер (ТЗ §6.3). */
export function cartItems(lines: CartLine[]): OrderSchemas['CartItem'][] {
  return lines.map((line) => ({ dishId: line.dishId, qty: line.qty, optionIds: line.optionIds }))
}

/**
 * Ошибки quote/заказа: `items[i]` — к i-й строке корзины (порядок тот же, что в `cartItems`),
 * остальные поля (`promoCode`, `subtotal`, `type`, `scheduledAt`…) — по имени поля.
 */
export function splitErrors(errors: OrderSchemas['FieldError'][] = []): { byLine: Map<number, string>; byField: Map<string, string> } {
  const byLine = new Map<number, string>()
  const byField = new Map<string, string>()
  for (const e of errors) {
    const m = /^items\[(\d+)\]/.exec(e.field)
    if (m) byLine.set(Number(m[1]), e.message)
    else byField.set(e.field, byField.has(e.field) ? `${byField.get(e.field)}. ${e.message}` : e.message)
  }
  return { byLine, byField }
}
