import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import i18n from '../i18n'
import { bodyOf, mockFetch, renderWithProviders } from '../test/staff'
import { keyBytes, PushButton } from './PushButton'

const subscription = { endpoint: 'https://fcm.googleapis.com/fcm/send/abc', keys: { p256dh: 'p', auth: 'a' } }

function stubBrowser(permission: NotificationPermission) {
  const subscribe = vi.fn(async () => ({ toJSON: () => subscription }))
  vi.stubGlobal('PushManager', class {})
  vi.stubGlobal('Notification', { permission: 'default', requestPermission: vi.fn(async () => permission) })
  Object.defineProperty(navigator, 'serviceWorker', {
    configurable: true,
    value: { ready: Promise.resolve({ pushManager: { subscribe } }) },
  })
  return subscribe
}

describe('PushButton', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
  })
  afterEach(() => {
    vi.unstubAllGlobals()
    delete (navigator as { serviceWorker?: unknown }).serviceWorker
  })

  it('подписывает браузер на заказ с ключом сервера', async () => {
    const subscribe = stubBrowser('granted')
    const fetchMock = mockFetch({
      'GET /order/api/push/public-key': { publicKey: 'AQID' },
      'POST /order/api/orders/tok/push-subscribe': undefined,
    })
    renderWithProviders(<PushButton subject="orders" token="tok" />)
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Уведомления в браузере' }))

    expect(await screen.findByRole('status')).toHaveTextContent('Уведомления включены')
    expect(subscribe).toHaveBeenCalledWith({ userVisibleOnly: true, applicationServerKey: new Uint8Array([1, 2, 3]) })
    expect(bodyOf(fetchMock, 'POST /order/api/orders/tok/push-subscribe')).toEqual(subscription)
  })

  it('отказ в разрешении — подсказка, подписки нет', async () => {
    const subscribe = stubBrowser('denied')
    mockFetch({ 'GET /order/api/push/public-key': { publicKey: 'AQID' } })
    renderWithProviders(<PushButton subject="reservations" token="tok" />)
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Уведомления в браузере' }))

    expect(await screen.findByText('Уведомления запрещены в настройках браузера')).toBeInTheDocument()
    expect(subscribe).not.toHaveBeenCalled()
  })

  it('нет кнопки: сервер выключил Web Push (503) или браузер не умеет', async () => {
    stubBrowser('granted')
    const fetchMock = mockFetch({})
    const { unmount } = renderWithProviders(<PushButton subject="orders" token="tok" />)
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalled())
    expect(screen.queryByRole('button')).not.toBeInTheDocument()
    unmount()

    vi.unstubAllGlobals()
    delete (navigator as { serviceWorker?: unknown }).serviceWorker
    renderWithProviders(<PushButton subject="orders" token="tok" />)
    expect(screen.queryByRole('button')).not.toBeInTheDocument()
  })

  it('ключ VAPID base64url → байты', () => {
    expect(keyBytes('-_8')).toEqual(new Uint8Array([251, 255]))
  })
})
