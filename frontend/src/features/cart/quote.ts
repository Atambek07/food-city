import type { OrderSchemas } from '../../api/client'
import type { CartLine } from '../../stores/cart'

/** Позиции корзины для quote и заказа: цены не передаём — их считает сервер (ТЗ §6.3). */
export function cartItems(lines: CartLine[]): OrderSchemas['CartItem'][] {
  return lines.map((line) =>
    line.comboId != null
      ? { comboId: line.comboId, qty: line.qty, optionIds: [], comboItems: line.comboItems ?? [] }
      : { dishId: line.dishId, qty: line.qty, optionIds: line.optionIds },
  )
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

/**
 * Позиция quote для каждой строки корзины — по индексу, как `items[i]`: сервер делит запрос по точкам, сохраняя порядок,
 * поэтому i-я строка точки = i-я позиция её группы. Комбо сервер раскладывает на блюда подряд (по одному на слот) —
 * строке комбо соответствует первое из них, с ценой комбо. Блюдо или количество не совпали (quote старый) — `undefined`.
 */
export function quoteItemsByLine(lines: CartLine[], quote: OrderSchemas['Quote'] | undefined, venueIdBySlug: (slug: string) => number | undefined): (OrderSchemas['OrderItem'] | undefined)[] {
  const seen = new Map<string, number>()
  return lines.map((line) => {
    const k = seen.get(line.venueSlug) ?? 0
    seen.set(line.venueSlug, k + (line.comboItems?.length || 1))
    const venueId = venueIdBySlug(line.venueSlug)
    const item = quote?.venues.find((v) => v.venueId === venueId)?.items[k]
    return item && item.dishId === line.dishId && item.qty === line.qty ? item : undefined
  })
}
