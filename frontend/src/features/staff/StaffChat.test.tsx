import { expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { StaffChat, StaffChatButton } from './StaffChat'

vi.mock('../../ws/useStomp', () => ({ useStomp: vi.fn() }))

it('переключает общий чат на личный и отправляет только выбранному коллеге', async () => {
  loginAs({ sub: '7', role: 'WAITER', hallId: 1 })
  const message = { id: 1, fromUserId: 60, fromName: 'Бек', createdAt: new Date().toISOString() }
  const fetch = mockFetch({
    'GET /order/api/staff/chat/contacts': [{ userId: 60, name: 'Бек', role: 'COOK' }],
    'GET /order/api/staff/chat': [{ ...message, text: 'Всем' }],
    'GET /order/api/staff/chat?with=60': [{ ...message, text: 'Личное' }],
    'POST /order/api/staff/chat': { ...message, text: 'Ответ' },
  })
  const user = userEvent.setup()
  renderWithProviders(<StaffChat />)
  expect(await screen.findByText('Всем')).toBeInTheDocument()
  await user.selectOptions(screen.getByLabelText('Собеседник'), await screen.findByRole('option', { name: 'Бек · Повар' }))
  expect(await screen.findByText('Личное')).toBeInTheDocument()
  expect(screen.queryByText('Всем')).toBeNull()
  await user.type(screen.getByLabelText('Сообщение'), ' Ответ ')
  await user.click(screen.getByRole('button', { name: 'Отправить' }))
  await waitFor(() => expect(bodyOf(fetch, 'POST /order/api/staff/chat')).toEqual({ toUserId: 60, text: 'Ответ' }))
  await user.selectOptions(screen.getByLabelText('Собеседник'), '')
  expect(await screen.findByText('Всем')).toBeInTheDocument()
})

it('открывает чат в шапке, отправляет в общий канал и закрывается по Escape', async () => {
  loginAs({ sub: '60', role: 'COOK', venueId: 1 })
  const fetch = mockFetch({
    'GET /order/api/staff/shifts/me': { current: { role: 'COOK', status: 'ON_SHIFT', workedMinutes: 5 } },
    'GET /order/api/staff/chat/contacts': [],
    'GET /order/api/staff/chat': [],
    'POST /order/api/staff/chat': {},
  })
  const user = userEvent.setup()
  renderWithProviders(<StaffChatButton />)
  await user.click(screen.getByRole('button', { name: 'Чат' }))
  expect(screen.getByRole('dialog', { name: 'Чат' })).toBeInTheDocument()
  await user.type(screen.getByLabelText('Сообщение'), '  ')
  expect(screen.getByRole('button', { name: 'Отправить' })).toBeDisabled()
  await user.type(screen.getByLabelText('Сообщение'), 'Готово{Enter}')
  await waitFor(() => expect(bodyOf(fetch, 'POST /order/api/staff/chat')).toEqual({ toUserId: null, text: 'Готово' }))
  await user.keyboard('{Escape}')
  expect(screen.queryByRole('dialog')).toBeNull()
})
