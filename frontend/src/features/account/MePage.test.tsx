import { afterEach, describe, expect, it } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { useAuth } from '../../stores/auth'
import { useMyOrders } from '../../stores/myOrders'
import { MePage } from './MePage'

const user = { id: 1, phone: '+996700123456', name: 'Айбек', role: 'CUSTOMER', active: true }
const accountOrder = {
  id: 5, number: 'F-0087', publicToken: 'acc', type: 'PICKUP', status: 'COMPLETED', paymentMethod: 'CASH', paymentStatus: 'PAID', customerName: 'Айбек', phone: '+996700123456',
  serveToTable: true, subtotal: '840.00', discount: '0.00', pointsUsed: '0.00', deliveryFee: '0.00', total: '840.00', lang: 'ru', createdAt: '2026-12-18T12:00:00+06:00',
  venueOrders: [{ id: 1, venueId: 1, venueName: { kg: 'KESE', ru: 'KESE' }, status: 'HANDED_OVER', subtotal: '840.00', items: [{ dishId: 1, name: { kg: 'Лагман', ru: 'Лагман' }, unitPrice: '840.00', qty: 1, lineTotal: '840.00', modifiers: [] }] }],
}

function renderMe() {
  return renderWithProviders(<Routes><Route path="/me" element={<MePage />} /></Routes>, '/me')
}

describe('MePage', () => {
  afterEach(() => {
    useAuth.getState().logout()
    useMyOrders.setState({ orders: [] })
  })

  it('гость без входа: заказы с этого устройства, «Очистить» и приглашение войти', async () => {
    mockFetch({})
    useMyOrders.getState().add({ token: 'tok', number: 'F-0142', createdAt: '2026-12-24T12:00:00+06:00' })
    renderMe()
    expect(screen.getByRole('link', { name: /F-0142/ })).toHaveAttribute('href', '/o/tok')
    expect(screen.getByRole('link', { name: 'Войти' })).toHaveAttribute('href', '/login?next=/me')
    await userEvent.click(screen.getByRole('button', { name: 'Очистить' }))
    expect(screen.queryByRole('link', { name: /F-0142/ })).not.toBeInTheDocument()
  })

  it('вошедший: профиль, заказы аккаунта, выход', async () => {
    loginAs({ role: 'CUSTOMER' })
    mockFetch({
      'GET /core/api/me': user,
      'GET /order/api/me/orders': [accountOrder],
      'GET /core/api/me/reservations': [{ id: 3, publicToken: 'bt', hallId: 2, startsAt: '2026-12-27T19:00:00+06:00', endsAt: '2026-12-27T21:00:00+06:00', guests: 4, name: 'Айбек', phone: '+996700123456', status: 'PENDING', createdAt: '2026-12-24T12:00:00+06:00', version: 0 }],
    })
    renderMe()
    expect(await screen.findByRole('heading', { name: 'Айбек' })).toBeInTheDocument()
    expect(await screen.findByRole('link', { name: /F-0087 · 18.12/ })).toHaveAttribute('href', '/o/acc')
    expect(await screen.findByRole('link', { name: /27.12 · Гостей: 4/ })).toHaveAttribute('href', '/b/bt')
    await userEvent.click(screen.getByRole('button', { name: 'Выйти' }))
    expect(useAuth.getState().accessToken).toBeNull()
  })

  it('баллы: баланс и история операций (ТЗ §6.9)', async () => {
    loginAs({ role: 'CUSTOMER' })
    mockFetch({
      'GET /core/api/me': user,
      'GET /order/api/me/orders': [],
      'GET /order/api/me/loyalty': {
        balance: '76.70',
        transactions: [
          { type: 'EARN', amount: '26.70', orderId: 2, createdAt: '2026-12-25T12:00:00+06:00' },
          { type: 'SPEND', amount: '-50.00', orderId: 2, createdAt: '2026-12-25T11:00:00+06:00' },
        ],
      },
    })
    renderMe()
    const card = await screen.findByRole('region', { name: 'Баллы' })
    expect(card).toHaveTextContent('76')
    expect(card).toHaveTextContent('Начислено')
    expect(card).toHaveTextContent('+26.70')
    expect(card).toHaveTextContent('Оплата баллами')
    expect(card).toHaveTextContent('-50.00')
  })

  it('заказов у аккаунта нет — пустое состояние', async () => {
    loginAs({ role: 'CUSTOMER' })
    mockFetch({ 'GET /core/api/me': user, 'GET /order/api/me/orders': [], 'GET /core/api/me/reservations': [] })
    renderMe()
    expect(await screen.findByRole('heading', { name: 'Айбек' })).toBeInTheDocument()
    expect(await screen.findAllByText('Заказов пока нет')).not.toHaveLength(0)
  })

  it('брони: 404 — пустой список; не клиент (кассир) — раздела и запроса нет', async () => {
    loginAs({ role: 'CUSTOMER' })
    mockFetch({ 'GET /core/api/me': user, 'GET /order/api/me/orders': [] })
    const view = renderMe()
    expect(await screen.findByText('Броней пока нет')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    view.unmount()

    loginAs({ role: 'CASHIER' })
    const fetchMock = mockFetch({ 'GET /core/api/me': user })
    renderMe()
    expect(await screen.findByRole('heading', { name: 'Айбек' })).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Мои брони' })).not.toBeInTheDocument()
    expect(fetchMock.mock.calls.some(([url]) => url === '/core/api/me/reservations')).toBe(false)
  })
})
