import { describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { bishkekParts } from '../../components/bishkekTime'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { FloorPage } from './FloorPage'

vi.mock('../../ws/useStomp', () => ({ useStomp: vi.fn() }))

const visit = (id: number, table: string, status: string, extra = {}) => ({
  id, tableNumber: table, hallId: 1, guests: 2, waiterId: 7, mine: false, status, openedAt: new Date().toISOString(),
  billRequestedAt: null, paidAt: null, ordersCount: 1, total: '350.00', amountDue: '350.00', ...extra,
})
const table = (id: number, number: string, x: number) => ({
  id, hallId: 1, number, capacity: 4, qrToken: 'qr-' + number, bookable: true, active: true, version: 0, x, y: 300, width: 100, height: 80, shape: 'RECT',
})
const FLOOR = {
  hallId: 1, at: new Date().toISOString(),
  tables: [{ visit: visit(5, '1-07', 'BILL_REQUESTED'), waiterName: 'Айгуль' }],
  waiters: [{ userId: 7, name: 'Айгуль', status: 'ON_BREAK', tables: 1, coverName: 'Бек' }, { userId: 60, name: 'Бек', status: 'ON_SHIFT', tables: 0, coverName: null }],
  staff: [{ userId: 80, name: 'Нурлан', role: 'COOK', status: 'ON_SHIFT' }],
  alerts: [
    { type: 'STAFF_CALL', severity: 'CRITICAL', visitId: null, tableNumber: null, minutes: 2, refId: 31, who: 'Бек', text: 'гость недоволен' },
    { type: 'BILL_WAITING', severity: 'WARN', visitId: 5, tableNumber: '1-07', minutes: 7, who: 'Айгуль' },
    { type: 'GUEST_CALL', severity: 'WARN', visitId: 5, tableNumber: '1-07', minutes: 1, refId: 32, who: 'Айгуль', text: null },
  ],
  requests: [{ id: 40, type: 'TASK', fromUserId: 1, fromName: 'Админ', toUserId: 60, toName: 'Бек', status: 'ACCEPTED', createdAt: new Date().toISOString(), mine: true, forMe: false, text: 'протереть меню', dueAt: new Date(Date.now() + 600_000).toISOString() },
    { id: 32, type: 'GUEST_CALL', fromUserId: null, fromName: 'Гость', toUserId: 60, toName: 'Бек', status: 'OPEN', createdAt: new Date().toISOString(), mine: false, forMe: false, text: null, tableNumber: '1-07', visitId: 5, dueAt: null }],
}

function routes(extra: Record<string, unknown> = {}) {
  return {
    'GET /core/api/admin/halls': [{ id: 1, name: { ru: '1 этаж', kg: '1-кабат' }, floor: 1, bookable: true }],
    'GET /order/api/admin/floor?hallId=1': FLOOR,
    'GET /core/api/admin/tables?hallId=1': [table(7, '1-07', 300), table(8, '1-08', 600)],
    [`GET /core/api/cashier/reservations?date=${bishkekParts().date}`]: [
      { id: 3, publicToken: 't', hallId: 1, tableId: 7, startsAt: new Date(Date.now() + 20 * 60_000).toISOString(), endsAt: new Date(Date.now() + 140 * 60_000).toISOString(), guests: 4, name: 'Нурлан', phone: '+996555000000', status: 'CONFIRMED', createdAt: '2026-12-27T10:00:00Z', version: 0 },
    ],
    ...extra,
  }
}

describe('«Зал» администратора (R6)', () => {
  it('предупреждения текстом, срочное первым; «Решено» закрывает вызов; стол занят под бронь', async () => {
    loginAs({ sub: '1', role: 'ADMIN' })
    const fetchMock = mockFetch(routes({ 'POST /order/api/admin/requests/31/done': { ...FLOOR.requests[0], id: 31, status: 'DONE' } }))
    const user = userEvent.setup()
    renderWithProviders(<FloorPage />)
    const alerts = within(await screen.findByRole('region', { name: /Предупреждения/ }))
    const items = await alerts.findAllByRole('listitem')
    expect(items[0]).toHaveTextContent('Срочно: Бек зовёт администратора: «гость недоволен»')
    expect(items[1]).toHaveTextContent('Стол 1-07 ждёт счёт 7 мин · Айгуль')
    // R7: вызов гостя по QR — тоже закрывается из «Зала»
    expect(items[2]).toHaveTextContent('Стол 1-07 зовёт официанта · 1 мин · Айгуль')
    expect(within(items[2]).getByRole('button', { name: 'Решено' })).toBeInTheDocument()
    // стол брони 1-07 ещё занят, гость через ~20 мин
    expect(await screen.findByText('Стол ещё занят — подготовьте к брони')).toBeInTheDocument()
    await user.click(within(items[0]).getByRole('button', { name: 'Решено' }))
    await waitFor(() => expect(fetchMock.mock.calls.some(([url, init]) => url === '/order/api/admin/requests/31/done' && init?.method === 'POST')).toBe(true))
  })

  it('панель стола: переназначить официанту; бронь → поручение подготовить стол', async () => {
    loginAs({ sub: '1', role: 'ADMIN' })
    const fetchMock = mockFetch(routes({
      'POST /order/api/admin/visits/5/waiter': { visit: visit(5, '1-07', 'BILL_REQUESTED', { waiterId: 60 }), waiterName: 'Бек' },
      'POST /order/api/admin/tasks': FLOOR.requests[0],
    }))
    const user = userEvent.setup()
    renderWithProviders(<FloorPage />)
    await user.click(await screen.findByRole('button', { name: /Стол 1-07 · просят счёт/ }))
    const panel = within(screen.getByRole('region', { name: 'Стол 1-07' }))
    // официант на перерыве — админ видит, кто подменяет
    expect(panel.getByText('Айгуль · на перерыве, подменяет Бек')).toBeInTheDocument()
    await user.selectOptions(panel.getByLabelText('Передать официанту'), 'Бек · столов: 0')
    await user.click(panel.getByRole('button', { name: 'Переназначить' }))
    await waitFor(() => expect(bodyOf(fetchMock, 'POST /order/api/admin/visits/5/waiter')).toEqual({ waiterId: 60 }))

    const collapsed = within(screen.getByRole('region', { name: 'Поручения и запросы' }))
    // форма свёрнута, пока поручение не нужно; вызов гостя — только в предупреждениях, без дубля здесь
    expect(collapsed.queryByLabelText('Кому')).not.toBeInTheDocument()
    expect(collapsed.queryByText(/зовёт официанта/)).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Поручить подготовить' }))
    // черновик пересоздаёт блок с открытой формой
    const tasks = within(screen.getByRole('region', { name: 'Поручения и запросы' }))
    expect((tasks.getByLabelText('Что сделать') as HTMLInputElement).value).toMatch(/^Подготовить стол 1-07 к брони \d\d:\d\d$/)
    // поручение повару: у его смены нет зала, зал берётся из «Зала»
    expect(within(tasks.getByRole('group', { name: 'Касса и кухня' })).getByRole('option', { name: 'Нурлан · Повар' })).toBeInTheDocument()
    await user.selectOptions(tasks.getByLabelText('Кому'), 'Нурлан · Повар')
    await user.click(tasks.getByRole('button', { name: 'Поручить' }))
    await waitFor(() => expect(bodyOf(fetchMock, 'POST /order/api/admin/tasks')).toMatchObject({ toUserId: 80, dueMinutes: 15, visitId: null, hallId: 1 }))
    expect(tasks.getByText(/Бек — в работе/)).toBeInTheDocument()
  })

  it('админ этажа: только свой зал — без выбора этажа и без ссылки в админку', async () => {
    loginAs({ sub: '90', role: 'FLOOR_ADMIN', hallId: 1 })
    const fetchMock = mockFetch(routes())
    renderWithProviders(<FloorPage />)
    expect(await screen.findByRole('heading', { name: 'Food City · Зал · 1 этаж' })).toBeInTheDocument()
    expect(await screen.findByRole('button', { name: /Стол 1-07 · просят счёт/ })).toBeInTheDocument()
    expect(screen.queryByLabelText('Этаж')).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Админка' })).not.toBeInTheDocument()
    expect(fetchMock.mock.calls.some(([url]) => url === '/order/api/admin/floor?hallId=1')).toBe(true)
  })
})
