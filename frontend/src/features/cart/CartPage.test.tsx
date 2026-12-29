import { beforeEach, describe, expect, it } from 'vitest'
import { act, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { bodyOf, mockFetch, renderWithProviders } from '../../test/staff'
import { useCart } from '../../stores/cart'
import { useTable } from '../../stores/table'
import { CartPage } from './CartPage'

const venues = [
  { id: 1, slug: 'kese', name: { kg: 'KESE Чайканасы', ru: 'KESE Чайкана' }, isPaused: false, isOpenNow: true, sortOrder: 1, ratingAvg: 0, ratingCount: 0, hours: [] },
  { id: 2, slug: 'tez', name: { kg: 'Tez Tez', ru: 'Tez Tez' }, isPaused: false, isOpenNow: true, sortOrder: 2, ratingAvg: 0, ratingCount: 0, hours: [] },
]
const item = (dishId: number, ru: string, price: string, qty = 1) => ({ id: null, dishId, name: { kg: ru, ru }, unitPrice: price, qty, lineTotal: price, modifiers: [] })
const quote = (errors: { field: string; message: string }[] = []) => ({
  venues: [
    { venueId: 1, venueName: venues[0].name, items: [item(101, 'Плов', '350.00')], subtotal: '350.00' },
    { venueId: 2, venueName: venues[1].name, items: [item(201, 'Пепперони', '685.00')], subtotal: '685.00' },
  ],
  subtotal: '1035.00', deliveryFee: '0.00', total: '1035.00', errors,
})

function fill() {
  const add = useCart.getState().add
  add({ venueSlug: 'kese', dishId: 101, name: { kg: 'Палоо', ru: 'Плов' }, optionIds: [], optionNames: [], unitCents: 35000 })
  add({ venueSlug: 'tez', dishId: 201, name: { kg: 'Пепперони', ru: 'Пепперони' }, optionIds: [], optionNames: [], unitCents: 65000 })
}

function renderCart() {
  return renderWithProviders(<Routes><Route path="/" element={<p>главная</p>} /><Route path="/cart" element={<CartPage />} /><Route path="/checkout" element={<p>оформление</p>} /></Routes>, '/cart')
}

describe('CartPage', () => {
  beforeEach(() => {
    useCart.getState().clear()
    useTable.getState().clearTable()
  })

  it('группы по точкам, итог от сервера, новая цена; переход к оформлению', async () => {
    fill()
    const fetch = mockFetch({ 'GET /core/api/venues': venues, 'POST /order/api/orders/quote': quote() })
    renderCart()
    expect(await screen.findByTestId('cart-total')).toHaveTextContent('1035 сом')
    expect(screen.getByRole('region', { name: 'KESE Чайкана' })).toHaveTextContent('Плов')
    expect(screen.getByRole('region', { name: 'Tez Tez' })).toHaveTextContent('Пепперони')
    expect(screen.getByText('Цена изменилась: была 650 сом — теперь 685 сом')).toBeInTheDocument()
    expect(bodyOf(fetch, 'POST /order/api/orders/quote')).toMatchObject({ type: 'PICKUP', items: [{ dishId: 101, qty: 1 }, { dishId: 201, qty: 1 }] })
    await userEvent.click(screen.getByRole('link', { name: 'Оформить · 1035 сом' }))
    expect(screen.getByText('оформление')).toBeInTheDocument()
  })

  it('ошибка позиции из quote — под строкой, оформить нельзя; удаление с «Вернуть»', async () => {
    fill()
    mockFetch({ 'GET /core/api/venues': venues, 'POST /order/api/orders/quote': quote([{ field: 'items[1]', message: 'Пепперони закончилась' }]) })
    renderCart()
    expect(await screen.findByText('Пепперони закончилась')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Оформить' })).toBeDisabled()

    await userEvent.click(screen.getByRole('button', { name: 'Убрать одну: Пепперони' }))
    expect(useCart.getState().lines).toHaveLength(1)
    // пока висит «Вернуть», гость снова добавил то же блюдо — после отмены удаления строки складываются
    act(() => useCart.getState().add({ venueSlug: 'tez', dishId: 201, name: { kg: 'Пепперони', ru: 'Пепперони' }, optionIds: [], optionNames: [], unitCents: 65000 }))
    await userEvent.click(screen.getByRole('button', { name: 'Вернуть' }))
    await waitFor(() => expect(useCart.getState().lines.map((l) => [l.dishId, l.qty])).toEqual([[101, 1], [201, 2]]))
  })

  it('за столом скрывает сохранённую корзину и не отправляет quote', async () => {
    fill()
    useTable.getState().setTable({ qrToken: 'qr-7', number: '1-07', hallName: { kg: '', ru: '1 этаж' } })
    const fetch = mockFetch({})
    renderCart()
    expect(await screen.findByText('главная')).toBeInTheDocument()
    expect(fetch).not.toHaveBeenCalled()
    expect(useCart.getState().lines).toHaveLength(2)
  })

  it('пустая корзина', () => {
    mockFetch({})
    renderCart()
    expect(screen.getByRole('heading', { name: 'Корзина пуста' })).toBeInTheDocument()
  })
})
