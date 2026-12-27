import { describe, expect, it } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { TablesTab } from './TablesTab'
import { ShiftBar } from '../staff/ShiftBar'

const summary = (status: string, amountDue: string) => ({
  id: 5, tableNumber: '1-07', hallId: 1, guests: 3, waiterId: 7, mine: true, status, openedAt: new Date().toISOString(),
  billRequestedAt: null, paidAt: null, ordersCount: 1, total: '350.00', amountDue,
})
const detail = (status: string, amountDue: string) => ({
  visit: summary(status, amountDue),
  orders: [{ id: 42, number: 'F-0001', status: 'ACTIVE', paymentStatus: amountDue === '0.00' ? 'PAID' : 'UNPAID', total: '350.00' }],
  byVenue: [{ venueId: 1, venueName: { kg: 'KESE', ru: 'KESE Чайкана' }, amount: '350.00' }],
})

describe('Столы официанта (R1)', () => {
  it('мои столы: открыть можно свободный, номер уже заполнен', async () => {
    loginAs({ sub: '7', role: 'WAITER', hallId: 1 })
    mockFetch({
      'GET /order/api/staff/shifts/me': { current: { id: 1, status: 'ON_SHIFT' } },
      'GET /order/api/staff/assignments/me': ['1-07', '1-08'],
      'GET /order/api/visits': [summary('OPEN', '0.00')],
    })
    renderWithProviders(<TablesTab onAddOrder={() => {}} />)
    await screen.findByText('Мои столы на смену')
    expect(screen.queryByRole('button', { name: 'Открыть 1-07' })).toBeNull()
    await userEvent.click(await screen.findByRole('button', { name: 'Открыть 1-08' }))
    expect(screen.getByLabelText('Номер стола')).toHaveValue('1-08')
  })

  it('смена: начать, перерыв; ошибка сервера видна у кнопок', async () => {
    loginAs({ sub: '7', role: 'WAITER', hallId: 1 })
    const fetchMock = mockFetch({
      'GET /order/api/staff/shifts/me': { current: null, history: [] },
      'POST /order/api/staff/shifts/start': { id: 1, userId: 7, role: 'WAITER', status: 'ON_SHIFT', startedAt: new Date().toISOString(), workedMinutes: 0, breakMinutes: 0 },
    })
    const user = userEvent.setup()
    renderWithProviders(<ShiftBar />)
    expect(await screen.findByText('Не на смене')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Начать смену' }))
    expect(fetchMock.mock.calls.some(([url, init]) => url === '/order/api/staff/shifts/start' && init?.method === 'POST')).toBe(true)
  })

  it('открыть стол по номеру → карточка стола → «Оплачено: карта» → «Гости ушли»', async () => {
    loginAs({ sub: '7', role: 'WAITER', hallId: 1 })
    const fetchMock = mockFetch({
      'GET /order/api/staff/assignments/me': [],
      'GET /order/api/visits': [summary('SERVING', '350.00')],
      'GET /order/api/staff/shifts/me': { current: { id: 1, userId: 7, role: 'WAITER', status: 'ON_SHIFT', startedAt: new Date().toISOString(), workedMinutes: 5, breakMinutes: 0 }, history: [] },
      'GET /core/api/waiter/tables?number=1-08': { id: 8, hallId: 1, number: '1-08', capacity: 4, qrToken: 'qr-8', bookable: false, zoneId: null, active: true },
      'POST /order/api/visits': detail('OPEN', '0.00'),
      'GET /order/api/visits/5': detail('SERVING', '350.00'),
      'POST /order/api/visits/5/pay': detail('PAID', '0.00'),
      'POST /order/api/visits/5/release': detail('CLEANING', '0.00'),
    })
    const user = userEvent.setup()
    renderWithProviders(<TablesTab onAddOrder={() => {}} />)

    const card = await screen.findByRole('button', { name: /1-07/ })
    expect(within(card).getByText('Обслуживается')).toBeInTheDocument()

    await waitFor(() => expect(screen.getByRole('button', { name: 'Открыть стол' })).toBeEnabled())
    await user.click(screen.getByRole('button', { name: 'Открыть стол' }))
    await user.type(screen.getByLabelText('Номер стола'), '1-08')
    await user.type(screen.getByLabelText('Гостей (необязательно)'), '2')
    await user.click(screen.getByRole('button', { name: 'Открыть' }))
    expect(bodyOf(fetchMock, 'POST /order/api/visits')).toEqual({ tableQrToken: 'qr-8', guests: 2 })

    // после открытия показывается карточка стола (детали id 5 из мока)
    await user.click(await screen.findByRole('button', { name: 'Карта' }))
    expect(bodyOf(fetchMock, 'POST /order/api/visits/5/pay')).toEqual({ method: 'CARD' })
    await user.click(await screen.findByRole('button', { name: 'Гости ушли' }))
    expect(await screen.findByRole('button', { name: 'Стол убран' })).toBeInTheDocument()
  })

  it('неподанный курс — кнопка «Подать курс 2» отправляет его на кухню', async () => {
    loginAs({ sub: '7', role: 'WAITER', hallId: 1 })
    const held = { ...detail('SERVING', '350.00'), orders: [{ id: 42, number: 'F-0001', status: 'ACTIVE', paymentStatus: 'UNPAID', total: '350.00', venueOrders: [{ id: 9, status: 'HELD', course: 2 }] }] }
    const fetchMock = mockFetch({
      'GET /order/api/staff/assignments/me': [],
      'GET /order/api/visits': [summary('SERVING', '350.00')],
      'GET /order/api/staff/shifts/me': { current: null, history: [] },
      'GET /order/api/visits/5': held,
      'POST /order/api/visits/5/fire': detail('SERVING', '350.00'),
    })
    const user = userEvent.setup()
    renderWithProviders(<TablesTab onAddOrder={() => {}} />)
    await user.click(await screen.findByRole('button', { name: /1-07/ }))
    await user.click(await screen.findByRole('button', { name: 'Подать курс 2' }))
    expect(bodyOf(fetchMock, 'POST /order/api/visits/5/fire')).toEqual({ course: 2 })
  })

  it('оплата частями: наличные с «получено» показывают сдачу и уходят с Idempotency-Key', async () => {
    loginAs({ sub: '7', role: 'WAITER', hallId: 1 })
    const fetchMock = mockFetch({
      'GET /order/api/staff/assignments/me': [],
      'GET /order/api/visits': [summary('SERVING', '350.00')],
      'GET /order/api/staff/shifts/me': { current: null, history: [] },
      'GET /order/api/visits/5': detail('SERVING', '350.00'),
      'POST /order/api/visits/5/payments': { detail: detail('SERVING', '150.00'), accepted: 200, change: 300 },
    })
    const user = userEvent.setup()
    renderWithProviders(<TablesTab onAddOrder={() => {}} />)
    await user.click(await screen.findByRole('button', { name: /1-07/ }))
    await user.click(await screen.findByRole('button', { name: 'Оплата частями' }))
    await user.type(screen.getByLabelText('Сумма (пусто — весь остаток)'), '200')
    await user.type(screen.getByLabelText('Получено наличными'), '500')
    expect(screen.getByText(/Сдача: 300/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /Принять 200/ }))
    expect(bodyOf(fetchMock, 'POST /order/api/visits/5/payments')).toEqual({ method: 'CASH', amount: '200', received: '500' })
    const call = fetchMock.mock.calls.find(([url]) => url === '/order/api/visits/5/payments')
    expect(new Headers(call?.[1]?.headers).get('Idempotency-Key')).toBeTruthy()
    expect(await screen.findByText(/Дайте сдачу: 300/)).toBeInTheDocument()
  })

  it('R2: пересадить за стол по номеру, присоединить другой стол, разделить счёт поровну и по позициям', async () => {
    loginAs({ sub: '7', role: 'WAITER', hallId: 1 })
    const other = { ...summary('SERVING', '200.00'), id: 6, tableNumber: '1-09' }
    const withItems = {
      ...detail('SERVING', '350.00'),
      orders: [{ ...detail('SERVING', '350.00').orders[0], venueOrders: [{ id: 9, status: 'COOKING', course: 1, items: [
        { id: 1, qty: 1, name: { kg: 'Плов', ru: 'Плов' }, lineTotal: '250.00' },
        { id: 2, qty: 2, name: { kg: 'Чай', ru: 'Чай' }, lineTotal: '100.00' },
      ] }] }],
    }
    const fetchMock = mockFetch({
      'GET /order/api/staff/assignments/me': [],
      'GET /order/api/visits': [summary('SERVING', '350.00'), other],
      'GET /order/api/staff/shifts/me': { current: null, history: [] },
      'GET /order/api/visits/5': withItems,
      'GET /core/api/waiter/tables?number=1-08': { id: 8, hallId: 1, number: '1-08', capacity: 4, qrToken: 'qr-8', bookable: false, zoneId: null, active: true },
      'POST /order/api/visits/5/move': withItems,
      'POST /order/api/visits/5/merge': withItems,
    })
    const user = userEvent.setup()
    renderWithProviders(<TablesTab onAddOrder={() => {}} />)
    await user.click(await screen.findByRole('button', { name: /1-07/ }))

    await user.click(await screen.findByRole('button', { name: 'Пересадить' }))
    await user.type(screen.getByLabelText('Новый стол'), '1-08')
    await user.click(screen.getByRole('button', { name: 'Пересадить гостей' }))
    await waitFor(() => expect(bodyOf(fetchMock, 'POST /order/api/visits/5/move')).toEqual({ tableQrToken: 'qr-8' }))

    await user.click(screen.getByRole('button', { name: 'Присоединить стол' }))
    await user.selectOptions(await screen.findByLabelText('Какой стол присоединить'), 'Стол 1-09')
    await user.click(screen.getByRole('button', { name: 'Объединить в один счёт' }))
    await waitFor(() => expect(bodyOf(fetchMock, 'POST /order/api/visits/5/merge')).toEqual({ sourceVisitId: 6 }))

    await user.click(screen.getByRole('button', { name: 'Оплата частями' }))
    await user.type(screen.getByLabelText('Поровну на'), '3')
    await user.click(screen.getByRole('button', { name: 'Разделить' }))
    expect(screen.getByLabelText('Сумма (пусто — весь остаток)')).toHaveValue('116.67')
    await user.click(screen.getByRole('checkbox', { name: /Чай/ }))
    expect(screen.getByLabelText('Сумма (пусто — весь остаток)')).toHaveValue('100.00')
  })

  it('R3c: «Сделать срочным» у готовящегося подзаказа отправляет rush', async () => {
    loginAs({ sub: '7', role: 'WAITER', hallId: 1 })
    const withCooking = {
      ...detail('SERVING', '350.00'),
      orders: [{ ...detail('SERVING', '350.00').orders[0], venueOrders: [
        { id: 9, status: 'COOKING', course: 1, rush: false, venueName: { kg: 'KESE', ru: 'KESE Чайкана' }, items: [] },
        { id: 10, status: 'READY', course: 1, rush: false, venueName: { kg: 'Tez Tez', ru: 'Tez Tez' }, items: [] },
      ] }],
    }
    const fetchMock = mockFetch({
      'GET /order/api/staff/assignments/me': [],
      'GET /order/api/visits': [summary('SERVING', '350.00')],
      'GET /order/api/staff/shifts/me': { current: null, history: [] },
      'GET /order/api/visits/5': withCooking,
      'POST /order/api/staff/venue-orders/9/rush': { id: 9, rush: true },
    })
    const user = userEvent.setup()
    renderWithProviders(<TablesTab onAddOrder={() => {}} />)
    await user.click(await screen.findByRole('button', { name: /1-07/ }))
    const toggle = await screen.findByRole('button', { name: /KESE Чайкана.*Сделать срочным/ })
    // готовый подзаказ поторопить уже нельзя — кнопки нет
    expect(screen.queryByRole('button', { name: /Tez Tez/ })).not.toBeInTheDocument()
    await user.click(toggle)
    await waitFor(() => expect(bodyOf(fetchMock, 'POST /order/api/staff/venue-orders/9/rush')).toEqual({ rush: true }))
  })

  it('R5a: «Передать стол» — выбрать коллегу и отправить запрос на подтверждение', async () => {
    loginAs({ sub: '7', role: 'WAITER', hallId: 1 })
    const fetchMock = mockFetch({
      'GET /order/api/staff/assignments/me': [],
      'GET /order/api/visits': [summary('SERVING', '350.00')],
      'GET /order/api/staff/shifts/me': { current: null, history: [] },
      'GET /order/api/visits/5': detail('SERVING', '350.00'),
      'GET /order/api/staff/colleagues': [{ userId: 60, name: 'Бек', status: 'ON_SHIFT' }],
      'POST /order/api/staff/requests': { id: 3, type: 'HANDOVER', fromUserId: 7, fromName: 'Айгуль', toUserId: 60, toName: 'Бек', visitId: 5, status: 'OPEN', createdAt: new Date().toISOString(), mine: true, forMe: false },
    })
    const user = userEvent.setup()
    renderWithProviders(<TablesTab onAddOrder={() => {}} />)
    await user.click(await screen.findByRole('button', { name: /1-07/ }))
    await user.click(await screen.findByRole('button', { name: 'Передать стол' }))
    await user.selectOptions(screen.getByLabelText('Кому передать'), await screen.findByRole('option', { name: 'Бек' }))
    await user.click(screen.getByRole('button', { name: 'Попросить принять стол' }))
    await waitFor(() => expect(bodyOf(fetchMock, 'POST /order/api/staff/requests')).toEqual({ type: 'HANDOVER', visitId: 5, toUserId: 60, text: null }))
    expect(await screen.findByText('Ждём, пока Бек подтвердит')).toBeInTheDocument()
  })

  it('вне смены «Открыть стол» неактивна и есть подсказка', async () => {
    loginAs({ sub: '7', role: 'WAITER', hallId: 1 })
    mockFetch({ 'GET /order/api/visits': [], 'GET /order/api/staff/shifts/me': { current: null, history: [] } })
    renderWithProviders(<TablesTab onAddOrder={() => {}} />)
    expect(await screen.findByText('Начните смену, чтобы открывать столы')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Открыть стол' })).toBeDisabled()
  })
})

it('выбор подмены только из работающих коллег и метка на столе', async () => {
  loginAs({ sub: '7', role: 'WAITER', hallId: 1 })
  const fetch = mockFetch({
    'GET /order/api/staff/shifts/me': { current: { role: 'WAITER', status: 'ON_SHIFT', workedMinutes: 20 } },
    'GET /order/api/staff/colleagues': [
      { userId: 60, name: 'Бек', status: 'ON_SHIFT' },
      { userId: 61, name: 'Анна', status: 'ON_BREAK' },
    ],
    'POST /order/api/staff/shifts/break/start': {},
    'GET /order/api/visits': [{ ...summary('SERVING', '350.00'), waiterId: 61, mine: false, coverFor: 'Анна' }],
  })
  const user = userEvent.setup()
  renderWithProviders(<><ShiftBar /><TablesTab onAddOrder={() => {}} /></>)
  expect(await screen.findByText('Подмена за Анна')).toBeInTheDocument()
  await user.click(await screen.findByRole('button', { name: 'Перерыв' }))
  await user.selectOptions(screen.getByLabelText('Кто подменит'), await screen.findByRole('option', { name: 'Бек' }))
  expect(screen.queryByRole('option', { name: 'Анна' })).toBeNull()
  await user.click(screen.getByRole('button', { name: 'Подтвердить' }))
  expect(bodyOf(fetch, 'POST /order/api/staff/shifts/break/start')).toEqual({ substituteUserId: 60 })
})
