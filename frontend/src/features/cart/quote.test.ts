import { describe, expect, it } from 'vitest'
import { cartItems, quoteItemsByLine, splitErrors } from './quote'

describe('splitErrors', () => {
  it('ошибки позиций — по индексу строки, остальные — по полю', () => {
    const { byLine, byField } = splitErrors([
      { field: 'items[1]', message: 'Закончилось' },
      { field: 'items[0].optionIds', message: 'Выберите порцию' },
      { field: 'promoCode', message: 'Промокод истёк' },
      { field: 'subtotal', message: 'Мин. сумма 500 сом' },
    ])
    expect([...byLine]).toEqual([[1, 'Закончилось'], [0, 'Выберите порцию']])
    expect(byField.get('promoCode')).toBe('Промокод истёк')
    expect(byField.get('subtotal')).toBe('Мин. сумма 500 сом')
  })
})

describe('quoteItemsByLine', () => {
  const line = (venueSlug: string, dishId: number, qty = 1, optionIds: number[] = []) => ({ key: `${dishId}:${optionIds}`, venueSlug, dishId, name: { kg: '', ru: '' }, optionIds, optionNames: [], unitCents: 0, qty })
  const item = (dishId: number, lineTotal: string, qty = 1) => ({ dishId, name: { kg: '', ru: '' }, unitPrice: lineTotal, qty, lineTotal, modifiers: [] })
  it('одно блюдо двумя строками с разными вариантами — каждая строка получает свою позицию', () => {
    const lines = [line('kese', 1, 1, [11]), line('tez', 5), line('kese', 1, 2, [12])]
    const quote = { venues: [{ venueId: 1, venueName: { kg: '', ru: '' }, items: [item(1, '350.00'), item(1, '900.00', 2)], subtotal: '0' }, { venueId: 2, venueName: { kg: '', ru: '' }, items: [item(5, '685.00')], subtotal: '0' }], subtotal: '0', discount: '0', pointsUsed: '0', deliveryFee: '0', total: '0', errors: [] }
    const bySlug = (slug: string) => ({ kese: 1, tez: 2 })[slug]
    expect(quoteItemsByLine(lines, quote, bySlug).map((i) => i?.lineTotal)).toEqual(['350.00', '685.00', '900.00'])
    // количество изменили, quote старый — не подставляем
    expect(quoteItemsByLine([line('kese', 1, 3, [11])], quote, bySlug)).toEqual([undefined])
  })

  it('комбо: сервер разложил его на блюда — строке комбо достаётся первое, следующая строка — после всех блюд комбо', () => {
    const combo = { ...line('tez', 201, 1), comboId: 7, comboItems: [{ dishId: 201, optionIds: [] }, { dishId: 211, optionIds: [] }] }
    const lines = [combo, line('tez', 5)]
    const quote = { venues: [{ venueId: 2, venueName: { kg: '', ru: '' }, items: [item(201, '700.00'), item(211, '0.00'), item(5, '685.00')], subtotal: '0' }], subtotal: '0', discount: '0', pointsUsed: '0', deliveryFee: '0', total: '0', errors: [] }
    expect(quoteItemsByLine(lines, quote, () => 2).map((i) => i?.lineTotal)).toEqual(['700.00', '685.00'])
    expect(cartItems(lines)[0]).toEqual({ comboId: 7, qty: 1, optionIds: [], comboItems: combo.comboItems })
    expect(cartItems(lines)[1]).toEqual({ dishId: 5, qty: 1, optionIds: [] })
  })
})
