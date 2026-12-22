import { beforeEach, describe, expect, it } from 'vitest'
import { cartTotalCents, useCart } from './cart'

const plov = { venueSlug: 'kese', dishId: 101, name: { kg: 'Палоо', ru: 'Плов' }, optionIds: [2, 1], optionNames: [], unitCents: 35000 }

describe('cart', () => {
  beforeEach(() => useCart.getState().clear())

  it('одинаковое блюдо с теми же вариантами складывается в одну строку', () => {
    useCart.getState().add(plov)
    useCart.getState().add({ ...plov, optionIds: [1, 2] })
    expect(useCart.getState().lines).toHaveLength(1)
    expect(useCart.getState().lines[0].qty).toBe(2)
    expect(cartTotalCents(useCart.getState().lines)).toBe(70000)
  })

  it('количество 0 убирает строку', () => {
    useCart.getState().add(plov)
    useCart.getState().setQty(useCart.getState().lines[0].key, 0)
    expect(useCart.getState().lines).toEqual([])
  })
})
