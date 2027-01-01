import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { useAuth } from '../../stores/auth'
import { useCheckoutDraft } from '../../stores/checkoutDraft'
import { useCart } from '../../stores/cart'
import { readCartBackup } from '../../stores/cartBackup'
import { useMyOrders } from '../../stores/myOrders'
import { useTable } from '../../stores/table'
import { CheckoutPage } from './CheckoutPage'

const quote = (patch: Record<string, unknown> = {}) => ({ venues: [], subtotal: '1050.00', deliveryFee: '0.00', total: '1050.00', errors: [], ...patch })
const order = (paymentMethod: string, paymentId: number | null) => ({
  id: 1, number: 'F-0142', publicToken: 'tok123', type: 'DELIVERY', status: 'AWAITING_PAYMENT', paymentMethod, paymentStatus: 'UNPAID', paymentId,
  phone: '+996 *** ** 56', serveToTable: false, subtotal: '1050.00', deliveryFee: '0.00', total: '1050.00', lang: 'ru', createdAt: '2026-12-24T12:00:00+06:00', venueOrders: [],
})

function renderCheckout(path = '/checkout') {
  return renderWithProviders(
    <Routes>
      <Route path="/" element={<p>главная</p>} />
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
    sessionStorage.clear()
    useCart.getState().clear()
    useTable.getState().clearTable()
    useCheckoutDraft.getState().clear()
    useAuth.getState().logout()
    useCart.getState().add({ venueSlug: 'kese', dishId: 101, name: { kg: 'Палоо', ru: 'Плов' }, optionIds: [11], optionNames: [], unitCents: 105000 })
  })

  it('без галочки согласия оформить нельзя; с галочкой — заказ с Idempotency-Key и переход к оплате', async () => {
    const fetch = mockFetch({ 'POST /order/api/orders/quote': quote(), 'POST /order/api/orders': order('ONLINE', 9001) })
    renderCheckout()
    await userEvent.type(screen.getByLabelText('Улица и дом'), 'Токтогула 112')
    await fillContacts()
    expect(screen.getByLabelText('Телефон')).toHaveValue('555 12 34 56')
    const submit = await screen.findByRole('button', { name: 'Оплатить · 1050 сом' })
    expect(submit).toBeDisabled()
    expect(screen.getByText('Отметьте согласие на обработку данных')).toBeInTheDocument()
    await userEvent.click(submit)
    expect(fetch.mock.calls.some(([url, init]) => url === '/order/api/orders' && init?.method === 'POST')).toBe(false)

    await userEvent.click(screen.getByRole('checkbox', { name: /согласен/ }))
    expect(submit).toBeEnabled()
    await userEvent.click(submit)
    expect(await screen.findByText('оплата')).toBeInTheDocument()
    expect(bodyOf(fetch, 'POST /order/api/orders')).toMatchObject({
      type: 'DELIVERY', customerName: 'Айбек', phone: '+996555123456', paymentMethod: 'ONLINE', consent: true, lang: 'ru',
      items: [{ dishId: 101, qty: 1, optionIds: [11] }],
    })
    const call = fetch.mock.calls.find(([url, init]) => url === '/order/api/orders' && init?.method === 'POST')
    expect(new Headers(call?.[1]?.headers).get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/)
    expect(useMyOrders.getState().orders[0]).toMatchObject({ token: 'tok123', number: 'F-0142' })
    // корзина очищена сразу, копия — для «Вернуть корзину» на /pay
    expect(useCart.getState().lines).toHaveLength(0)
    expect(readCartBackup('tok123')).toHaveLength(1)
    expect(sessionStorage.getItem('fc-checkout-attempt')).toBeNull()
  })

  it('за столом прямой переход к оформлению возвращает в меню', async () => {
    useTable.getState().setTable({ qrToken: 'qr-7', number: '1-07', hallName: { kg: '', ru: '1 этаж' } })
    const fetch = mockFetch({})
    renderCheckout()
    expect(await screen.findByText('главная')).toBeInTheDocument()
    expect(fetch).not.toHaveBeenCalled()
  })

  it('доставка: quote после адреса, стоимость и минимальная сумма от сервера', async () => {
    const fetch = mockFetch({
      'POST /order/api/orders/quote': quote({ subtotal: '350.00', deliveryFee: '150.00', total: '500.00', errors: [{ field: 'subtotal', message: 'Минимальная сумма заказа на доставку — 1000.00 сом' }] }),
    })
    renderCheckout('/checkout?type=PICKUP')
    expect(screen.queryByRole('radio', { name: 'С собой' })).not.toBeInTheDocument()
    expect(screen.getByText('Введите адрес — посчитаем доставку')).toBeInTheDocument()
    expect(fetch.mock.calls.some(([url]) => url === '/order/api/orders/quote')).toBe(false)
    await userEvent.type(screen.getByLabelText('Улица и дом'), 'Токтогула 112')
    expect(await screen.findByText('Минимальная сумма заказа на доставку — 1000.00 сом')).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Итог' })).toHaveTextContent('Доставка150 сом')
    // quote ушёл один раз и с полным адресом (debounce 600 мс), а не на первую букву
    const quotes = fetch.mock.calls.filter(([url]) => url === '/order/api/orders/quote')
    expect(quotes).toHaveLength(1)
    expect(bodyOf(fetch, 'POST /order/api/orders/quote')).toMatchObject({ type: 'DELIVERY', delivery: { address: 'Токтогула 112' } })
    await fillContacts()
    await userEvent.click(screen.getByRole('checkbox', { name: /согласен/ }))
    expect(screen.getByRole('button', { name: /Оплатить/ })).toBeDisabled()
  })

  it('Idempotency-Key: повтор того же тела после сбоя — тот же ключ, изменили форму — новый; после успеха повторного заказа нет', async () => {
    const answers = [new Response(JSON.stringify({ type: 'about:blank', title: 'x', status: 503 }), { status: 503 }), new Response(JSON.stringify({ type: 'about:blank', title: 'x', status: 503 }), { status: 503 })]
    const keys: string[] = []
    const fetch = vi.fn(async (url: string, init?: RequestInit) => {
      if (url === '/order/api/orders/quote') return new Response(JSON.stringify(quote()))
      keys.push(new Headers(init?.headers).get('Idempotency-Key')!)
      return answers.shift() ?? new Response(JSON.stringify(order('CASH', null)), { status: 201 })
    })
    vi.stubGlobal('fetch', fetch)
    const view = renderCheckout()
    await userEvent.type(screen.getByLabelText('Улица и дом'), 'Токтогула 112')
    await fillContacts()
    await userEvent.click(screen.getByRole('checkbox', { name: /согласен/ }))
    await userEvent.click(screen.getByRole('radio', { name: 'Наличными курьеру' }))
    const submit = await screen.findByRole('button', { name: 'Оформить · 1050 сом' })
    await userEvent.click(submit)
    await screen.findByRole('alert')
    await userEvent.click(submit)
    await screen.findByRole('alert')
    expect(keys[1]).toBe(keys[0])
    await userEvent.type(screen.getByLabelText('Имя'), 'а')
    await userEvent.click(submit)
    expect(await screen.findByText('статус')).toBeInTheDocument()
    expect(keys[2]).not.toBe(keys[0])

    view.unmount()
    renderCheckout()
    expect(screen.getByRole('heading', { name: 'Корзина пуста' })).toBeInTheDocument()
    expect(keys).toHaveLength(3)
  })

  it('черновик: ушёл в меню и вернулся — адрес, контакты и оплата на месте, согласие — заново', async () => {
    mockFetch({ 'POST /order/api/orders/quote': quote() })
    const view = renderCheckout()
    await userEvent.type(screen.getByLabelText('Улица и дом'), 'Токтогула 112')
    await userEvent.type(screen.getByLabelText('Кв.'), '5')
    await fillContacts()
    await userEvent.type(screen.getByLabelText('Комментарий к заказу'), 'без лука')
    await userEvent.click(screen.getByRole('radio', { name: 'Наличными курьеру' }))
    await userEvent.click(screen.getByRole('checkbox', { name: /согласен/ }))
    view.unmount()

    renderCheckout()
    expect(screen.getByLabelText('Улица и дом')).toHaveValue('Токтогула 112')
    expect(screen.getByLabelText('Кв.')).toHaveValue('5')
    expect(screen.getByLabelText('Имя')).toHaveValue('Айбек')
    expect(screen.getByLabelText('Телефон')).toHaveValue('555 12 34 56')
    expect(screen.getByLabelText('Комментарий к заказу')).toHaveValue('без лука')
    expect(screen.getByRole('radio', { name: 'Наличными курьеру' })).toBeChecked()
    expect(screen.getByRole('checkbox', { name: /согласен/ })).not.toBeChecked()
    expect(JSON.parse(localStorage.getItem('fc-checkout') ?? '{}').state.address.address).toBe('Токтогула 112')
  })

  it('клиент: последний адрес подставлен сам, другой — одним нажатием, ненужный удаляется', async () => {
    loginAs({ role: 'CUSTOMER' })
    const saved = [
      { id: 2, address: 'Чуй 100', entrance: '1', floor: '3', apartment: '12', landmark: null },
      { id: 1, address: 'Токтогула 1', entrance: null, floor: null, apartment: null, landmark: 'у аптеки' },
    ]
    const fetch = mockFetch({
      'GET /core/api/me': { id: 7, name: 'Айбек', phone: '+996555123456', role: 'CUSTOMER' },
      'GET /order/api/me/addresses': saved,
      'DELETE /order/api/me/addresses/2': undefined,
      'POST /order/api/orders/quote': quote(),
      'POST /order/api/orders': order('CASH', null),
    })
    renderCheckout()
    const list = await screen.findByRole('list', { name: 'Мои адреса' })
    expect(screen.getByLabelText('Улица и дом')).toHaveValue('Чуй 100')
    expect(screen.getByRole('button', { name: 'Чуй 100, Кв. 12' })).toHaveAttribute('aria-pressed', 'true')
    expect(list).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Токтогула 1' }))
    expect(screen.getByLabelText('Улица и дом')).toHaveValue('Токтогула 1')
    expect(screen.getByLabelText('Кв.')).toHaveValue('')
    expect(screen.getByLabelText('Ориентир для курьера')).toHaveValue('у аптеки')
    expect(screen.getByLabelText('Имя')).toHaveValue('Айбек')

    await userEvent.click(screen.getByRole('button', { name: 'Удалить адрес «Чуй 100, Кв. 12»' }))
    expect(fetch.mock.calls.some(([url, init]) => url === '/order/api/me/addresses/2' && init?.method === 'DELETE')).toBe(true)

    await userEvent.click(screen.getByRole('radio', { name: 'Наличными курьеру' }))
    await userEvent.click(screen.getByRole('checkbox', { name: /согласен/ }))
    await userEvent.click(await screen.findByRole('button', { name: 'Оформить · 1050 сом' }))
    expect(await screen.findByText('статус')).toBeInTheDocument()
    // сервер запоминает адрес из самого заказа — отдельного запроса нет
    expect(bodyOf(fetch, 'POST /order/api/orders')).toMatchObject({ delivery: { address: 'Токтогула 1', entrance: null, apartment: null, landmark: 'у аптеки' } })
  })
})
