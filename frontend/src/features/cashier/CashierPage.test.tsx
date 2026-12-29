import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import i18n from '../../i18n'
import { useCart, useStaffCart } from '../../stores/cart'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { CashierPage } from './CashierPage'

vi.mock('../../ws/useStomp', () => ({ useStomp: vi.fn() }))

const order = (id: number, paymentStatus: string, extra = {}) => ({
  id, number: `F-01${id}`, publicToken: 't', type: 'PICKUP', status: 'ACTIVE', paymentMethod: 'CASH', paymentStatus,
  customerName: 'Айгуль', phone: '+996555123456', serveToTable: false, subtotal: '350.00',
  deliveryFee: '0.00', total: '350.00', lang: 'ru', createdAt: '2026-12-24T10:00:00+06:00',
  venueOrders: [{ id: id * 10, venueId: 1, venueName: { kg: 'KESE', ru: 'KESE' }, status: 'NEW', subtotal: '350.00', items: [{ id: 1, dishId: 101, name: { kg: 'Лагман', ru: 'Лагман' }, unitPrice: '350.00', qty: 1, lineTotal: '350.00', modifiers: [] }] }],
  ...extra,
})
const menu = {
  venue: { id: 1, slug: 'kese', name: { kg: 'KESE', ru: 'KESE' }, isPaused: false, isOpenNow: true, sortOrder: 1, ratingAvg: 0, ratingCount: 0, hours: [] },
  categories: [{ id: 10, venueId: 1, name: { kg: 'Ысык', ru: 'Горячие' }, sortOrder: 1, dishes: [{ id: 101, venueId: 1, categoryId: 10, name: { kg: 'Лагман', ru: 'Лагман' }, price: '350.00', prepMinutes: 10, tags: [], available: true, version: 1, modifierGroups: [] }] }],
  combos: [],
}

describe('CashierPage', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    loginAs({ role: 'CASHIER' })
    useCart.getState().clear()
    useStaffCart.getState().clear()
  })
  afterEach(() => vi.unstubAllGlobals())

  it('регистрирует внешний заказ без контактов и показывает метку в списке', async () => {
    const external = order(43, 'PAID', { source: 'YANDEX', externalRef: '001' })
    const fetchMock = mockFetch({
      'GET /order/api/cashier/orders': [external],
      'GET /core/api/venues': [menu.venue],
      'GET /core/api/venues/kese/menu': menu,
      'POST /order/api/cashier/external-orders': external,
    })
    const user = userEvent.setup()
    renderWithProviders(<CashierPage />)
    expect(await screen.findByText('Яндекс №001')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Внешний заказ' }))
    await user.selectOptions(screen.getByLabelText('Источник'), 'YANDEX')
    await user.type(screen.getByLabelText('Номер у агрегатора'), ' 001 ')
    await user.click(await screen.findByRole('button', { name: /Лагман/ }))
    await user.click(screen.getByRole('button', { name: /В корзину/ }))
    await user.click(screen.getByRole('button', { name: 'Отправить на кухню' }))
    expect(await screen.findByRole('status')).toHaveTextContent('F-0143')
    expect(bodyOf(fetchMock, 'POST /order/api/cashier/external-orders')).toEqual({
      source: 'YANDEX', externalRef: '001', customerName: null, phone: null, items: [{ dishId: 101, qty: 1, optionIds: [] }],
    })
  })

  it('поиск, деталь, «Оплачено: наличные»', async () => {
    const fetchMock = mockFetch({
      'GET /order/api/cashier/orders': [order(41, 'UNPAID')],
      'GET /order/api/cashier/orders?q=F-0142': [order(42, 'UNPAID')],
      'POST /order/api/cashier/orders/42/mark-paid': order(42, 'PAID'),
    })
    const user = userEvent.setup()
    renderWithProviders(<CashierPage />)
    expect(await screen.findByText('F-0141')).toBeInTheDocument()
    await user.type(screen.getByLabelText('Номер заказа или телефон'), 'F-0142')
    await user.click(screen.getByRole('button', { name: 'Найти' }))
    await user.click(await screen.findByRole('button', { name: /F-0142/ }))
    const detail = screen.getByRole('region', { name: 'F-0142' })
    expect(within(detail).getByText(/Айгуль/)).toBeInTheDocument()
    await user.click(within(detail).getByRole('button', { name: 'Наличные' }))
    expect(bodyOf(fetchMock, 'POST /order/api/cashier/orders/42/mark-paid')).toEqual({ method: 'CASH' })
  })

  it('смена не открыта — «Наличные» недоступны, карта и QR работают', async () => {
    const fetchMock = mockFetch({
      'GET /order/api/cashier/orders': [order(41, 'UNPAID')],
      'GET /order/api/cashier/shift': { current: null },
      'POST /order/api/cashier/orders/41/mark-paid': order(41, 'PAID'),
    })
    const user = userEvent.setup()
    renderWithProviders(<CashierPage />)
    await user.click(await screen.findByRole('button', { name: /F-0141/ }))
    const detail = screen.getByRole('region', { name: 'F-0141' })
    await waitFor(() => expect(within(detail).getByRole('button', { name: 'Наличные' })).toBeDisabled())
    await user.click(within(detail).getByRole('button', { name: 'Карта' }))
    expect(bodyOf(fetchMock, 'POST /order/api/cashier/orders/41/mark-paid')).toEqual({ method: 'CARD' })
  })

  it('ошибка без подробностей от сервера — понятный текст, а не служебный заголовок', async () => {
    mockFetch({ 'GET /order/api/cashier/orders': [order(41, 'UNPAID')] }) // mark-paid не замокан → 404 без detail
    const user = userEvent.setup()
    renderWithProviders(<CashierPage />)
    await user.click(await screen.findByRole('button', { name: /F-0141/ }))
    await user.click(within(screen.getByRole('region', { name: 'F-0141' })).getByRole('button', { name: 'Карта' }))
    const detail = screen.getByRole('region', { name: 'F-0141' })
    expect(await within(detail).findByRole('alert')).toHaveTextContent('Не найдено — ссылка устарела или неверна')
  })

  it('отмена неоплаченного требует причину', async () => {
    const fetchMock = mockFetch({ 'GET /order/api/cashier/orders': [order(42, 'UNPAID')], 'POST /order/api/cashier/orders/42/cancel': order(42, 'UNPAID', { status: 'CANCELLED' }) })
    const user = userEvent.setup()
    renderWithProviders(<CashierPage />)
    await user.click(await screen.findByRole('button', { name: /F-0142/ }))
    await user.click(screen.getByRole('button', { name: 'Отменить заказ' }))
    const dialog = screen.getByRole('dialog')
    expect(within(dialog).getByRole('button', { name: 'Подтвердить' })).toBeDisabled()
    await user.type(within(dialog).getByLabelText('Причина'), 'Гость ушёл')
    await user.click(within(dialog).getByRole('button', { name: 'Подтвердить' }))
    expect(bodyOf(fetchMock, 'POST /order/api/cashier/orders/42/cancel')).toEqual({ reason: 'Гость ушёл' })
  })

  it('оплаченный — только возврат, без кнопок оплаты', async () => {
    mockFetch({ 'GET /order/api/cashier/orders': [order(42, 'PAID')] })
    const user = userEvent.setup()
    renderWithProviders(<CashierPage />)
    await user.click(await screen.findByRole('button', { name: /F-0142/ }))
    expect(screen.getByRole('button', { name: 'Возврат' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Наличные' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Отменить заказ' })).not.toBeInTheDocument()
  })

  it('новый заказ за гостя «с собой» — CASH, состав из корзины', async () => {
    const fetchMock = mockFetch({
      'GET /order/api/cashier/orders': [],
      'GET /core/api/venues': [menu.venue],
      'GET /core/api/venues/kese/menu': menu,
      'POST /order/api/cashier/orders': order(43, 'UNPAID'),
    })
    const user = userEvent.setup()
    renderWithProviders(<CashierPage />)
    await user.click(screen.getByRole('button', { name: 'Новый заказ' }))
    await user.click(await screen.findByRole('button', { name: /Лагман/ }))
    await user.click(screen.getByRole('button', { name: /В корзину/ }))
    await user.type(screen.getByLabelText('Имя гостя'), 'Айгуль')
    await user.type(screen.getByLabelText('Телефон гостя'), '555123456')
    await user.click(screen.getByLabelText('Гость согласен на обработку данных'))
    await user.click(screen.getByRole('button', { name: 'Отправить на кухню' }))
    expect(await screen.findByRole('status')).toHaveTextContent('F-0143')
    expect(useCart.getState().lines).toHaveLength(0) // корзина гостя не тронута
    expect(bodyOf(fetchMock, 'POST /order/api/cashier/orders')).toMatchObject({
      type: 'PICKUP', paymentMethod: 'CASH', consent: true, phone: '+996555123456', customerName: 'Айгуль', items: [{ dishId: 101, qty: 1, optionIds: [] }],
    })
  })
})
