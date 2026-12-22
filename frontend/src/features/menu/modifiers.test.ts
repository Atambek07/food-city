import { describe, expect, it } from 'vitest'
import { invalidGroups, priceWithOptions, toggleOption } from './modifiers'
import { fromCents, toCents } from './money'
import type { Schemas } from '../../api/client'

const option = (id: number, priceDelta = '0.00') => ({ id, groupId: 1, name: { kg: '', ru: '' }, priceDelta, available: true, sortOrder: id })
const group = (over: Partial<Schemas['ModifierGroup']>): Schemas['ModifierGroup'] => ({
  id: 1, dishId: 1, name: { kg: '', ru: '' }, type: 'SINGLE', minSelect: 0, maxSelect: 1, required: false, sortOrder: 1,
  options: [option(11), option(12, '50.00')], ...over,
})

describe('money', () => {
  it('считает в тыйынах без ошибок float', () => {
    expect(toCents('350.00')).toBe(35000)
    expect(toCents('0.1') + toCents('0.2')).toBe(30)
    expect(fromCents(35050)).toBe('350.50')
    expect(fromCents(35000)).toBe('350')
  })
})

describe('modifiers', () => {
  it('SINGLE заменяет выбор, обязательную группу нельзя снять повторным нажатием', () => {
    const g = group({ required: true, minSelect: 1 })
    let s = toggleOption({}, g, 11)
    s = toggleOption(s, g, 12)
    expect(s[1]).toEqual([12])
    expect(toggleOption(s, g, 12)[1]).toEqual([12])
  })

  it('MULTI не даёт выбрать больше maxSelect', () => {
    const g = group({ type: 'MULTI', maxSelect: 1 })
    const s = toggleOption(toggleOption({}, g, 11), g, 12)
    expect(s[1]).toEqual([11])
  })

  it('обязательная группа без выбора невалидна', () => {
    const g = group({ required: true, minSelect: 1 })
    expect(invalidGroups([g], {})).toEqual([1])
    expect(invalidGroups([g], { 1: [11] })).toEqual([])
  })

  it('цена складывает надбавки выбранных вариантов', () => {
    expect(priceWithOptions(35000, [group({})], { 1: [12] }, toCents)).toBe(40000)
  })
})
