import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import i18n from '../i18n'
import { useAuth } from '../stores/auth'
import { fakeJwt, loginAs, mockFetch, renderWithProviders } from '../test/staff'
import { StaffLoginPage } from '../features/staff/StaffLoginPage'
import { RequireRole } from './RequireRole'
import { ensureFreshToken } from '../api/client'

function renderGuarded() {
  return renderWithProviders(
    <Routes>
      <Route path="/staff/login" element={<StaffLoginPage />} />
      <Route path="/kitchen" element={<RequireRole roles={['COOK']}><p>экран кухни</p></RequireRole>} />
    </Routes>,
    '/kitchen',
  )
}

describe('защита маршрутов по роли', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    useAuth.getState().logout()
  })
  afterEach(() => vi.unstubAllGlobals())

  it('без входа — форма входа, после входа поваром — обратно на кухню', async () => {
    const fetchMock = mockFetch({
      'POST /core/api/auth/login': { accessToken: fakeJwt({ role: 'COOK', venueId: 1 }), refreshToken: 'r', expiresIn: 900, user: {} },
    })
    const user = userEvent.setup()
    renderGuarded()
    expect(screen.getByRole('heading', { name: 'Вход для сотрудников' })).toBeInTheDocument()
    await user.type(screen.getByLabelText('Телефон'), '555123456')
    await user.type(screen.getByLabelText('Пароль'), 'secret123')
    await user.click(screen.getByRole('button', { name: 'Войти' }))
    expect(await screen.findByText('экран кухни')).toBeInTheDocument()
    expect(JSON.parse(fetchMock.mock.calls[0][1]!.body as string)).toEqual({ phone: '+996555123456', password: 'secret123' })
  })

  it('неверный пароль — одна общая ошибка', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ type: '/problems/unauthorized', title: 'x', status: 401 }), { status: 401 })))
    const user = userEvent.setup()
    renderGuarded()
    await user.type(screen.getByLabelText('Телефон'), '555123456')
    await user.type(screen.getByLabelText('Пароль'), 'bad')
    await user.click(screen.getByRole('button', { name: 'Войти' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Неверный телефон или пароль')
  })

  it('чужая роль — «Нет доступа», экран не показан', () => {
    loginAs({ role: 'WAITER', hallId: 1 })
    renderGuarded()
    expect(screen.getByRole('alert')).toHaveTextContent('Нет доступа')
    expect(screen.queryByText('экран кухни')).not.toBeInTheDocument()
  })

  it('нужная роль — экран открыт', () => {
    loginAs({ role: 'COOK', venueId: 1 })
    renderGuarded()
    expect(screen.getByText('экран кухни')).toBeInTheDocument()
  })

  it('истёкший access обновляется по refresh, отказ refresh — выход', async () => {
    useAuth.getState().setTokens(fakeJwt({ role: 'COOK' }, -10), 'r1')
    const fresh = fakeJwt({ role: 'COOK' })
    mockFetch({ 'POST /core/api/auth/refresh': { accessToken: fresh, refreshToken: 'r2', expiresIn: 900, user: {} } })
    expect(await ensureFreshToken()).toBe(fresh)
    expect(useAuth.getState().refreshToken).toBe('r2')

    useAuth.getState().setTokens(fakeJwt({ role: 'COOK' }, -10), 'bad')
    mockFetch({})
    expect(await ensureFreshToken()).toBeNull()
    expect(useAuth.getState().accessToken).toBeNull()
  })
})
