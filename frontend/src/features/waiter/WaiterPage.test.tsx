import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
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
    expect(await screen.findByText(/^Подавать нечего/)).toBeInTheDocument()
  })

  it('счёт стола по точкам и «Оплачено: карта»', async () => {
    const fetchMock = mockFetch({ 'GET /order/api/waiter/ready': [], 'GET /order/api/waiter/tables/1-07/bill': bill, 'POST /order/api/waiter/orders/42/mark-paid': order })
    const user = userEvent.setup()
    renderWithProviders(<WaiterPage />)
    await user.click(screen.getByRole('button', { name: 'Счёт' }))
    await user.type(screen.getByLabelText('Номер стола'), '1-07')
    await user.click(screen.getByRole('button', { name: 'Показать' }))
    const section = await screen.findByRole('region', { name: 'Стол 1-07' })
    expect(within(section).getByText('Tez Tez')).toBeInTheDocument()
    expect(within(section).getByText('1290 сом')).toBeInTheDocument()
    await user.click(within(section).getByRole('button', { name: 'Карта' }))
    expect(bodyOf(fetchMock, 'POST /order/api/waiter/orders/42/mark-paid')).toEqual({ method: 'CARD' })
  })

  it('заказ за столом: поиск блюда, без имени — подписан столом, без телефона — без согласия; наличные без кассы недоступны', async () => {
    const dish = (id: number, ru: string) => ({ id, venueId: 1, categoryId: 10, name: { kg: ru, ru }, price: '350.00', prepMinutes: 10, tags: [], available: true, version: 1, modifierGroups: [] })
    const menu = {
      venue: { id: 1, slug: 'kese', name: { kg: 'KESE', ru: 'KESE' }, isPaused: false, isOpenNow: true, sortOrder: 1, ratingAvg: 0, ratingCount: 0, hours: [] },
      categories: [{ id: 10, venueId: 1, name: { kg: 'Ысык', ru: 'Горячие' }, sortOrder: 1, dishes: [dish(101, 'Лагман'), dish(102, 'Плов')] }],
      combos: [],
    }
    const fetchMock = mockFetch({
      'GET /order/api/waiter/ready': [],
      'GET /order/api/staff/cash-registers': [],
      'GET /core/api/venues': [menu.venue],
      'GET /core/api/venues/kese/menu': menu,
      'GET /core/api/waiter/tables?number=1-07': { id: 7, hallId: 1, number: '1-07', capacity: 4, qrToken: 'qr-7', bookable: false, zoneId: null, active: true },
      'POST /order/api/orders': { id: 50, number: 'F-0150', publicToken: 't' },
    })
    const user = userEvent.setup()
    renderWithProviders(<WaiterPage />)
    await user.click(screen.getByRole('button', { name: 'Заказ' }))
    await user.type(await screen.findByRole('searchbox', { name: 'Найти блюдо' }), 'пло')
    expect(screen.queryByRole('button', { name: /Лагман/ })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /Плов/ }))
    await user.click(screen.getByRole('button', { name: /В корзину/ }))
    expect(screen.getByRole('link', { name: /К заказу · 1 позиция/ })).toHaveAttribute('href', '#staff-cart')
    expect(screen.queryByLabelText('Гость согласен на обработку данных')).not.toBeInTheDocument()
    expect(screen.getByRole('option', { name: 'Наличные' })).toBeDisabled()
    await user.type(screen.getByLabelText('Номер стола'), '1-07')
    await user.click(screen.getByRole('button', { name: 'Отправить на кухню' }))
    await waitFor(() => expect(bodyOf(fetchMock, 'POST /order/api/orders')).toMatchObject({ type: 'DINE_IN', customerName: 'Стол 1-07', phone: null, tableQrToken: 'qr-7' }))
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
