import { afterEach, describe, expect, it, vi } from 'vitest'
import { act, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { fakeJwt, renderWithProviders } from '../../test/staff'
import { useAuth } from '../../stores/auth'
import { useStomp } from '../../ws/useStomp'
import '../../i18n'
import { UserNotifications } from './UserNotifications'

vi.mock('../../ws/useStomp', () => ({ useStomp: vi.fn() }))

describe('UserNotifications (личная очередь, ЛР 8)', () => {
  afterEach(() => {
    useAuth.getState().logout()
    vi.mocked(useStomp).mockClear()
  })

  it('клиент подписан на /user/queue/notifications и видит смену статуса со ссылкой на заказ', async () => {
    useAuth.getState().setTokens(fakeJwt({ sub: '42', role: 'CUSTOMER' }), 'r')
    renderWithProviders(<UserNotifications />)
    const [topic, onMessage] = vi.mocked(useStomp).mock.calls.at(-1)!
    expect(topic).toBe('/user/queue/notifications')
    act(() => onMessage({ token: 'tok', number: 'A-007', status: 'READY' }))
    expect(screen.getByRole('link', { name: /Заказ №A-007: Готово/ })).toHaveAttribute('href', '/o/tok')
    act(() => onMessage({ token: 'tok', number: 'A-007', status: 'OUT_FOR_DELIVERY' }))
    expect(screen.getByText('Заказ №A-007: В пути')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Скрыть уведомление' }))
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
  })

  it('гость без входа и персонал не подписываются', () => {
    renderWithProviders(<UserNotifications />)
    expect(vi.mocked(useStomp).mock.calls.at(-1)![0]).toBeNull()
    useAuth.getState().setTokens(fakeJwt({ sub: '7', role: 'WAITER', hallId: 1 }), 'r')
    renderWithProviders(<UserNotifications />)
    expect(vi.mocked(useStomp).mock.calls.at(-1)![0]).toBeNull()
  })
})
