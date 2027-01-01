import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import i18n from '../i18n'
import { useAuth } from '../stores/auth'
import { fakeJwt, loginAs, mockFetch, renderWithProviders } from '../test/staff'
import { StaffLoginPage } from '../features/staff/StaffLoginPage'
import { RequireRole } from './RequireRole'
import { api, ensureFreshToken } from '../api/client'
import { safeNext } from './safeNext'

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
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('{}', { status: 401 })))
    expect(await ensureFreshToken()).toBeNull()
    expect(useAuth.getState().accessToken).toBeNull()
  })
})

describe('refresh и next', () => {
  beforeEach(() => useAuth.getState().logout())
  afterEach(() => vi.unstubAllGlobals())

  it('5xx и сеть на refresh не разлогинивают, параллельные вызовы — один запрос', async () => {
    const old = fakeJwt({ role: 'COOK' }, 30)
    useAuth.getState().setTokens(old, 'r1')
    const fetchMock = vi.fn().mockResolvedValue(new Response('{}', { status: 503 }))
    vi.stubGlobal('fetch', fetchMock)
    const [a, b] = await Promise.all([ensureFreshToken(), ensureFreshToken()])
    expect(a).toBe(old)
    expect(b).toBe(old)
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(useAuth.getState().refreshToken).toBe('r1')

    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('offline')))
    expect(await ensureFreshToken()).toBe(old)
    expect(useAuth.getState().accessToken).toBe(old)
  })

  it('вышел во время refresh — ответ не записывается', async () => {
    useAuth.getState().setTokens(fakeJwt({ role: 'COOK' }, 30), 'r1')
    vi.stubGlobal('fetch', vi.fn(async () => {
      useAuth.getState().logout()
      return new Response(JSON.stringify({ accessToken: fakeJwt({ role: 'COOK' }), refreshToken: 'r2' }), { status: 200 })
    }))
    await ensureFreshToken()
    expect(useAuth.getState().accessToken).toBeNull()
  })

  it('часы устройства отстают: сервер ответил 401 — один refresh и повтор запроса', async () => {
    const stale = fakeJwt({ role: 'COOK' }) // по часам планшета жив ещё 15 минут
    const fresh = fakeJwt({ role: 'COOK', v: 2 })
    useAuth.getState().setTokens(stale, 'r1')
    const fetchMock = vi.fn(async (url: string, init?: RequestInit) => {
      if (url === '/core/api/auth/refresh') {
        return new Response(JSON.stringify({ accessToken: fresh, refreshToken: 'r2' }), { status: 200 })
      }
      const auth = new Headers(init?.headers).get('Authorization')
      return auth === `Bearer ${fresh}`
        ? new Response(JSON.stringify([]), { status: 200 })
        : new Response(JSON.stringify({ type: 'about:blank', title: 'Токен истёк', status: 401 }), { status: 401 })
    })
    vi.stubGlobal('fetch', fetchMock)
    expect(await api('order', '/api/kitchen/orders')).toEqual([])
    expect(useAuth.getState().refreshToken).toBe('r2')
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })

  it('401 и после refresh — ошибка, без бесконечных повторов', async () => {
    useAuth.getState().setTokens(fakeJwt({ role: 'COOK' }), 'r1')
    const fetchMock = vi.fn(async (url: string) => url === '/core/api/auth/refresh'
      ? new Response('{}', { status: 401 })
      : new Response(JSON.stringify({ type: 'about:blank', title: 'Токен истёк', status: 401 }), { status: 401 }))
    vi.stubGlobal('fetch', fetchMock)
    await expect(api('order', '/api/kitchen/orders')).rejects.toMatchObject({ problem: { status: 401 } })
    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(useAuth.getState().accessToken).toBeNull()
  })

  it('публичный вызов без Authorization и без refresh', async () => {
    useAuth.getState().setTokens(fakeJwt({ role: 'COOK' }, 30), 'r1')
    const fetchMock = mockFetch({ 'GET /order/api/board': { preparing: [], ready: [] } })
    await api('order', '/api/board', { auth: false })
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(new Headers(fetchMock.mock.calls[0][1]!.headers).has('Authorization')).toBe(false)
  })

  it('next — только свой путь и не страница входа', () => {
    expect(safeNext('/kitchen')).toBe('/kitchen')
    expect(safeNext('//evil.com')).toBeNull()
    expect(safeNext('/\\evil.com')).toBeNull()
    expect(safeNext('https://evil.com')).toBeNull()
    expect(safeNext('/staff/login?next=/x')).toBeNull()
    expect(safeNext(null)).toBeNull()
  })
})
