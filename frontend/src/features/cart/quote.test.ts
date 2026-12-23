import { describe, expect, it } from 'vitest'
import { splitErrors } from './quote'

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
