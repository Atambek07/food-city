import { beforeEach, describe, expect, it } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { bodyOf, mockFetch, renderWithProviders } from '../../test/staff'
import { useCart } from '../../stores/cart'
import { useMyOrders } from '../../stores/myOrders'
import { useTable } from '../../stores/table'
import { CheckoutPage } from './CheckoutPage'

const venues = [{ id: 1, slug: 'kese', name: { kg: 'KESE', ru: 'KESE' }, isPaused: false, isOpenNow: true, sortOrder: 1, ratingAvg: 0, ratingCount: 0, hours: [] }]
const quote = (patch: Record<string, unknown> = {}) => ({ venues: [], subtotal: '350.00', discount: '0.00', pointsUsed: '0.00', deliveryFee: '0.00', total: '350.00', errors: [], ...patch })
const order = (paymentMethod: string, paymentId: number | null) => ({
  id: 1, number: 'F-0142', publicToken: 'tok123', type: 'PICKUP', status: 'AWAITING_PAYMENT', paymentMethod, paymentStatus: 'UNPAID', paymentId,
  phone: '+996 *** ** 56', serveToTable: true, subtotal: '350.00', discount: '0.00', pointsUsed: '0.00', deliveryFee: '0.00', total: '350.00', lang: 'ru', createdAt: '2026-12-24T12:00:00+06:00', venueOrders: [],
})

function renderCheckout(path = '/checkout') {
  return renderWithProviders(
    <Routes>
      <Route path="/checkout" element={<CheckoutPage />} />
      <Route path="/pay/:paymentId" element={<p>оплата</p>} />
      <Route path="/o/:token" element={<p>статус</p>} />
    </Routes>,
    path,
  )
}

async function fillContacts() {
  await userEvent.type(screen.getByLabelText('Имя'), 'Айбек')
  await userEvent.type(screen.getByLabelText('Телефон'), '555123456')
}

describe('CheckoutPage', () => {
  beforeEach(() => {
    useCart.getState().clear()
    useTable.getState().clearTable()
    useCart.getState().add({ venueSlug: 'kese', dishId: 101, name: { kg: 'Палоо', ru: 'Плов' }, optionIds: [11], optionNames: [], unitCents: 35000 })
  })

  it('без галочки согласия оформить нельзя; с галочкой — заказ с Idempotency-Key и переход к оплате', async () => {
    const fetch = mockFetch({ 'GET /core/api/venues': venues, 'POST /order/api/orders/quote': quote(), 'POST /order/api/orders': order('ONLINE', 9001) })
    renderCheckout()
    await fillContacts()
    expect(screen.getByLabelText('Телефон')).toHaveValue('555 12 34 56')
    const submit = await screen.findByRole('button', { name: 'Оплатить · 350 сом' })
    expect(submit).toBeDisabled()
    expect(screen.getByText('Отметьте согласие на обработку данных')).toBeInTheDocument()
    await userEvent.click(submit)
    expect(fetch.mock.calls.some(([url, init]) => url === '/order/api/orders' && init?.method === 'POST')).toBe(false)

    await userEvent.click(screen.getByRole('checkbox', { name: /согласен/ }))
    expect(submit).toBeEnabled()
    await userEvent.click(submit)
    expect(await screen.findByText('оплата')).toBeInTheDocument()
    expect(bodyOf(fetch, 'POST /order/api/orders')).toMatchObject({
      type: 'PICKUP', customerName: 'Айбек', phone: '+996555123456', paymentMethod: 'ONLINE', consent: true, lang: 'ru',
      items: [{ dishId: 101, qty: 1, optionIds: [11] }],
    })
    const call = fetch.mock.calls.find(([url, init]) => url === '/order/api/orders' && init?.method === 'POST')
    expect(new Headers(call?.[1]?.headers).get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/)
    expect(useMyOrders.getState().orders[0]).toMatchObject({ token: 'tok123', number: 'F-0142' })
    // онлайн-оплата: корзина ждёт результата банка
    expect(useCart.getState().lines).toHaveLength(1)
  })

  it('за столом из QR, оплата официанту — стол в заказе, корзина очищена, переход на статус', async () => {
    useTable.getState().setTable({ qrToken: 'qr-7', number: '1-07', hallName: { kg: '', ru: '1 этаж' } })
    const fetch = mockFetch({ 'GET /core/api/venues': venues, 'POST /order/api/orders/quote': quote(), 'POST /order/api/orders': order('CASH', null) })
    renderCheckout()
    expect(screen.getByRole('radio', { name: 'За столом' })).toBeChecked()
    await userEvent.click(screen.getByRole('radio', { name: 'Заберу сам на выдаче' }))
    await userEvent.click(screen.getByRole('radio', { name: 'На месте — официанту' }))
    await fillContacts()
    await userEvent.click(screen.getByRole('checkbox', { name: /согласен/ }))
    await userEvent.click(await screen.findByRole('button', { name: 'Оформить · 350 сом' }))
    expect(await screen.findByText('статус')).toBeInTheDocument()
    expect(bodyOf(fetch, 'POST /order/api/orders')).toMatchObject({ type: 'DINE_IN', tableQrToken: 'qr-7', serveToTable: false, paymentMethod: 'CASH' })
    expect(useCart.getState().lines).toHaveLength(0)
  })

  it('доставка: quote после адреса, стоимость и минимальная сумма от сервера', async () => {
    const fetch = mockFetch({
      'GET /core/api/venues': venues,
      'POST /order/api/orders/quote': quote({ deliveryFee: '150.00', total: '500.00', errors: [{ field: 'subtotal', message: 'Минимальная сумма заказа на доставку — 500.00 сом' }] }),
    })
    renderCheckout('/checkout?type=DELIVERY')
    expect(screen.getByText('Введите адрес — посчитаем доставку')).toBeInTheDocument()
    expect(fetch.mock.calls.some(([url]) => url === '/order/api/orders/quote')).toBe(false)
    await userEvent.type(screen.getByLabelText('Улица и дом'), 'Токтогула 112')
    expect(await screen.findByText('Минимальная сумма заказа на доставку — 500.00 сом')).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Итог' })).toHaveTextContent('Доставка150 сом')
    await waitFor(() => expect(bodyOf(fetch, 'POST /order/api/orders/quote')).toMatchObject({ type: 'DELIVERY', delivery: { address: 'Т' } }))
    await fillContacts()
    await userEvent.click(screen.getByRole('checkbox', { name: /согласен/ }))
    expect(screen.getByRole('button', { name: /Оплатить/ })).toBeDisabled()
  })
})
