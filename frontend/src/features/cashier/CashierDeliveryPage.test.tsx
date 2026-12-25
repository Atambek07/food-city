import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import i18n from '../../i18n'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { CashierDeliveryPage } from './CashierDeliveryPage'

vi.mock('../../ws/useStomp', () => ({ useStomp: () => {} }))

const order = (id: number, status: string, paymentStatus: string, courier: unknown = null) => ({
  id, number: `F-00${id}`, publicToken: `t${id}`, type: 'DELIVERY', status, paymentMethod: 'CASH', paymentStatus, paymentId: null,
  customerName: 'Айгуль', phone: '+996555000001', tableNumber: null, serveToTable: false, subtotal: '700.00', discount: '0.00', pointsUsed: '0.00',
  deliveryFee: '150.00', total: '850.00', lang: 'ru', createdAt: '2026-12-26T00:00:00+06:00',
  delivery: { address: 'Чуй 100', apartment: '12', courier, sentAt: null, deliveredAt: null }, venueOrders: [],
})

describe('CashierDeliveryPage (AT-08)', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    loginAs({ role: 'CASHIER', sub: '50' })
  })
  afterEach(() => vi.unstubAllGlobals())

  it('готовый — выбрать курьера и отправить; в пути без оплаты — сначала «Оплачено», «Доставлено» недоступно', async () => {
    const fetchMock = mockFetch({
      'GET /order/api/cashier/orders': [order(1, 'READY_FOR_DELIVERY', 'UNPAID'), order(2, 'OUT_FOR_DELIVERY', 'UNPAID', { id: 7, name: 'Бакыт', phone: '+996555777777', active: true })],
      'GET /order/api/admin/couriers?active=true': [{ id: 7, name: 'Бакыт', phone: '+996555777777', active: true }],
      'POST /order/api/cashier/orders/1/assign-courier': order(1, 'OUT_FOR_DELIVERY', 'UNPAID'),
      'POST /order/api/cashier/orders/2/mark-paid': order(2, 'OUT_FOR_DELIVERY', 'PAID'),
    })
    const user = userEvent.setup()
    renderWithProviders(<CashierDeliveryPage />, '/cashier/delivery')

    const ready = await screen.findByRole('region', { name: /Готовы к отправке/ })
    await user.selectOptions(await within(ready).findByLabelText('Курьер для F-001'), '7')
    await user.click(within(ready).getByRole('button', { name: 'Отправить' }))
    expect(bodyOf(fetchMock, 'POST /order/api/cashier/orders/1/assign-courier')).toEqual({ courierId: 7 })

    const out = screen.getByRole('region', { name: /В пути/ })
    expect(within(out).getByText(/Курьер: Бакыт/)).toBeInTheDocument()
    expect(within(out).getByRole('button', { name: 'Доставлено' })).toBeDisabled()
    await user.click(within(out).getByRole('button', { name: 'Оплачено' }))
    expect(bodyOf(fetchMock, 'POST /order/api/cashier/orders/2/mark-paid')).toEqual({ method: 'CASH' })
  })

  it('справочник курьеров недоступен (BK-09) — понятное сообщение', async () => {
    mockFetch({ 'GET /order/api/cashier/orders': [order(1, 'READY_FOR_DELIVERY', 'PAID')] })
    renderWithProviders(<CashierDeliveryPage />, '/cashier/delivery')
    expect(await screen.findByText(/справочник курьеров ещё не подключён/)).toBeInTheDocument()
  })
})
