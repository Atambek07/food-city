import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import i18n from '../../i18n'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { qrTokenFrom, resolveTableToken } from '../staff/StaffOrderForm'
import { WaiterPage } from './WaiterPage'

vi.mock('../../ws/useStomp', () => ({ useStomp: vi.fn() }))

const ticket = {
  id: 15, venueId: 1, venueName: { kg: 'KESE', ru: 'KESE' }, status: 'READY', subtotal: '350.00', readyAt: new Date().toISOString(),
  items: [{ id: 1, dishId: 101, name: { kg: 'Лагман', ru: 'Лагман' }, unitPrice: '350.00', qty: 1, lineTotal: '350.00', modifiers: [] }],
  orderId: 42, orderNumber: 'F-0142', orderType: 'DINE_IN', tableNumber: '1-07', serveToTable: true, paymentStatus: 'UNPAID', suggestedEtaMinutes: 10, createdAt: '2026-12-24T10:00:00+06:00',
}
const order = { id: 42, number: 'F-0142', total: '1290.00' }
const bill = {
  tableNumber: '1-07', orders: [order], total: '1290.00',
  byVenue: [{ venueId: 1, venueName: { kg: 'KESE', ru: 'KESE' }, amount: '700.00' }, { venueId: 2, venueName: { kg: 'Tez Tez', ru: 'Tez Tez' }, amount: '590.00' }],
}

describe('WaiterPage', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    loginAs({ role: 'WAITER', hallId: 1 })
  })
  afterEach(() => vi.unstubAllGlobals())

  it('к подаче → «Подано» убирает карточку', async () => {
    const fetchMock = mockFetch({ 'GET /order/api/waiter/ready': [ticket], 'POST /order/api/waiter/venue-orders/15/served': { ...ticket, status: 'HANDED_OVER' } })
    const user = userEvent.setup()
    renderWithProviders(<WaiterPage />)
    // R1: первая вкладка — «Столы», к подаче переходят сами
    await user.click(await screen.findByRole('button', { name: 'К подаче · 1' }))
    expect(await screen.findByText('Стол 1-07')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'К подаче · 1' })).toHaveAttribute('aria-pressed', 'true')
    await user.click(screen.getByRole('button', { name: 'Подано' }))
    expect(fetchMock.mock.calls.some(([url]) => url === '/order/api/waiter/venue-orders/15/served')).toBe(true)
    expect(await screen.findByText('Пусто')).toBeInTheDocument()
  })

  it('счёт стола по точкам и «Оплачено: карта»', async () => {
    const fetchMock = mockFetch({ 'GET /order/api/waiter/ready': [], 'GET /order/api/waiter/tables/1-07/bill': bill, 'POST /order/api/waiter/orders/42/mark-paid': order })
    const user = userEvent.setup()
    renderWithProviders(<WaiterPage />)
    await user.click(screen.getByRole('button', { name: 'Счёт стола' }))
    await user.type(screen.getByLabelText('Номер стола'), '1-07')
    await user.click(screen.getByRole('button', { name: 'Показать' }))
    const section = await screen.findByRole('region', { name: 'Стол 1-07' })
    expect(within(section).getByText('Tez Tez')).toBeInTheDocument()
    expect(within(section).getByText('1290 сом')).toBeInTheDocument()
    await user.click(within(section).getByRole('button', { name: 'Карта' }))
    expect(bodyOf(fetchMock, 'POST /order/api/waiter/orders/42/mark-paid')).toEqual({ method: 'CARD' })
  })

  it('код стола берётся из ссылки QR', () => {
    expect(qrTokenFrom('https://foodcity.kg/t/abc123?x=1')).toBe('abc123')
    expect(qrTokenFrom(' abc123 ')).toBe('abc123')
  })

  it('номер стола → qrToken своего зала из core; ссылка QR — без запроса', async () => {
    const fetchMock = mockFetch({ 'GET /core/api/waiter/tables?number=1-07': { id: 7, hallId: 1, number: '1-07', capacity: 4, qrToken: 'qr-7', bookable: false, zoneId: null, active: true } })
    expect(await resolveTableToken(' 1-07 ')).toBe('qr-7')
    expect(await resolveTableToken('https://foodcity.kg/t/abc123')).toBe('abc123')
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })
})
