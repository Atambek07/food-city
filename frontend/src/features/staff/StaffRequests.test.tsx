import { describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { StaffRequests, StaffTasksButton, useStaffRequests } from './StaffRequests'

vi.mock('../../ws/useStomp', () => ({ useStomp: vi.fn() }))

const request = (id: number, extra = {}) => ({
  id, type: 'HANDOVER', fromUserId: 7, fromName: 'Айгуль', toUserId: 60, toName: 'Бек', visitId: 5, tableNumber: '1-07',
  text: 'ухожу на обед', status: 'OPEN', createdAt: new Date().toISOString(), expiresAt: null, mine: false, forMe: true, ...extra,
})

function Panel() {
  const { query } = useStaffRequests()
  return <StaffRequests query={query} />
}

describe('Запросы сотрудников (R5a)', () => {
  it('входящая передача стола: «Принять стол» отправляет accept', async () => {
    loginAs({ sub: '60', role: 'WAITER', hallId: 1 })
    const fetchMock = mockFetch({
      'GET /order/api/staff/requests': [request(3), request(4, { type: 'HELP', visitId: null, tableNumber: null, status: 'DONE' })],
      'POST /order/api/staff/requests/3/accept': request(3, { status: 'ACCEPTED' }),
    })
    const user = userEvent.setup()
    renderWithProviders(<Panel />)
    expect(await screen.findByText('Передача стола · Стол 1-07')).toBeInTheDocument()
    expect(screen.getByText('От: Айгуль')).toBeInTheDocument()
    expect(screen.getByText('«ухожу на обед»')).toBeInTheDocument()
    expect(screen.getByText(/Нужна помощь — выполнено/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Принять стол' }))
    await waitFor(() => expect(fetchMock.mock.calls.some(([url, init]) => url === '/order/api/staff/requests/3/accept' && init?.method === 'POST')).toBe(true))
  })

  it('поручение администратора (R6): «Принять» → в работе → «Выполнено»', async () => {
    loginAs({ sub: '60', role: 'WAITER', hallId: 1 })
    const task = request(8, { type: 'TASK', fromName: 'Админ', visitId: null, tableNumber: null, text: 'протереть меню', dueAt: new Date().toISOString() })
    const fetchMock = mockFetch({
      'GET /order/api/staff/requests': [task],
      'POST /order/api/staff/requests/8/accept': { ...task, status: 'ACCEPTED' },
    })
    const user = userEvent.setup()
    renderWithProviders(<Panel />)
    expect(await screen.findByText('Поручение')).toBeInTheDocument()
    expect(screen.getByText(/^Срок \d\d:\d\d$/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Принять' }))
    await waitFor(() => expect(fetchMock.mock.calls.some(([url, init]) => url === '/order/api/staff/requests/8/accept' && init?.method === 'POST')).toBe(true))
  })

  it('новый запрос: «Нужна помощь» всем в зале или коллеге', async () => {
    loginAs({ sub: '7', role: 'WAITER', hallId: 1 })
    const fetchMock = mockFetch({
      'GET /order/api/staff/requests': [],
      'GET /order/api/staff/colleagues': [{ userId: 60, name: 'Бек', status: 'ON_SHIFT' }],
      'POST /order/api/staff/requests': request(9, { type: 'HELP', mine: true, forMe: false }),
    })
    const user = userEvent.setup()
    renderWithProviders(<Panel />)
    await user.click(await screen.findByRole('button', { name: 'Новый запрос' }))
    await user.selectOptions(screen.getByLabelText('Кому'), await screen.findByRole('option', { name: 'Бек' }))
    await user.type(screen.getByLabelText('Комментарий (необязательно)'), 'большой стол')
    await user.click(screen.getByRole('button', { name: 'Отправить' }))
    await waitFor(() => expect(bodyOf(fetchMock, 'POST /order/api/staff/requests')).toEqual({ type: 'HELP', toUserId: 60, text: 'большой стол' }))
  })

  it('поручения повару: счётчик в шапке, в окне только список — без формы запроса залу', async () => {
    loginAs({ sub: '80', role: 'COOK', venueId: 3 })
    const task = request(9, { type: 'TASK', fromName: 'Админ', toUserId: 80, visitId: null, tableNumber: null, text: 'плов на 1-07 первым', dueAt: new Date().toISOString() })
    const fetchMock = mockFetch({
      'GET /order/api/staff/requests': [task],
      'POST /order/api/staff/requests/9/accept': { ...task, status: 'ACCEPTED' },
    })
    const user = userEvent.setup()
    renderWithProviders(<StaffTasksButton />)
    await user.click(await screen.findByRole('button', { name: 'Поручения · 1' }))
    expect(screen.getByText('«плов на 1-07 первым»')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Новый запрос' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Принять' }))
    await waitFor(() => expect(fetchMock.mock.calls.some(([url, init]) => url === '/order/api/staff/requests/9/accept' && init?.method === 'POST')).toBe(true))
  })

  it('повар без смены: отдельная кнопка «Начать смену», «Поручения» не подсвечены (без смены поручений не будет)', async () => {
    loginAs({ sub: '80', role: 'COOK', venueId: 3 })
    const fetchMock = mockFetch({
      'GET /order/api/staff/requests': [],
      'GET /order/api/staff/shifts/me': { current: null, history: [] },
      'POST /order/api/staff/shifts/start': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<StaffTasksButton />)
    expect(screen.getByRole('button', { name: 'Поручения' })).toHaveClass('border')
    await user.click(await screen.findByRole('button', { name: 'Начать смену' }))
    await waitFor(() => expect(fetchMock.mock.calls.some(([url, init]) => url === '/order/api/staff/shifts/start' && init?.method === 'POST')).toBe(true))
  })
})

