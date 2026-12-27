import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import i18n from '../../i18n'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { KitchenPage } from './KitchenPage'

vi.mock('../../ws/useStomp', () => ({ useStomp: vi.fn() }))

const item = { id: 1, dishId: 101, name: { kg: 'Ташкент палоосу', ru: 'Плов ташкентский' }, station: 'HOT', unitPrice: '350.00', qty: 2, lineTotal: '700.00', modifiers: [] }
const ticket = (id: number, status: string, extra = {}) => ({
  id, venueId: 1, venueName: { kg: 'KESE', ru: 'KESE' }, status, subtotal: '700.00', items: [item],
  orderId: id, orderNumber: `F-01${id}`, orderType: 'DINE_IN', tableNumber: '1-07', serveToTable: true,
  paymentStatus: 'UNPAID', suggestedEtaMinutes: 12, createdAt: '2026-12-24T10:00:00+06:00', ...extra,
})

describe('KitchenPage', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    loginAs({ role: 'COOK', venueId: 1 })
  })
  afterEach(() => vi.unstubAllGlobals())

  it('показывает канал и номер оплаченного заказа на билете', async () => {
    mockFetch({
      'GET /order/api/kitchen/orders': [ticket(42, 'NEW', {
        orderType: 'PICKUP', paymentStatus: 'PAID', source: 'GLOVO', externalRef: 'A-01',
      })],
    })
    renderWithProviders(<KitchenPage />)
    expect(await screen.findByText('Glovo №A-01')).toBeInTheDocument()
    expect(screen.queryByText('Не оплачено')).not.toBeInTheDocument()
  })

  it('раскладывает подзаказы по колонкам и принимает с ETA', async () => {
    const fetchMock = mockFetch({
      'GET /order/api/kitchen/orders': [ticket(42, 'NEW'), ticket(43, 'COOKING', { etaMinutes: 10, acceptedAt: new Date().toISOString() }), ticket(44, 'READY')],
      'POST /order/api/kitchen/orders/42/accept': ticket(42, 'COOKING'),
    })
    const user = userEvent.setup()
    renderWithProviders(<KitchenPage />)

    await screen.findByText('F-0142')
    const newColumn = screen.getByRole('region', { name: /Новые/ })
    expect(within(newColumn).getByText('F-0142')).toBeInTheDocument()
    expect(within(newColumn).getByText('Не оплачено')).toBeInTheDocument()
    expect(within(screen.getByRole('region', { name: /Готовятся/ })).getByText('F-0143')).toBeInTheDocument()
    expect(within(screen.getByRole('region', { name: /Готовы/ })).getByRole('button', { name: 'Выдано' })).toBeInTheDocument()

    await user.click(within(newColumn).getByRole('button', { name: 'Принять' }))
    const dialog = screen.getByRole('dialog', { name: 'Принять F-0142' })
    await user.click(within(dialog).getByRole('button', { name: '+5' }))
    await user.click(within(dialog).getByRole('button', { name: 'Принять · 17 мин' }))
    expect(bodyOf(fetchMock, 'POST /order/api/kitchen/orders/42/accept')).toEqual({ etaMinutes: 17 })
  })

  it('R3c: «Срочно» сверху колонки; «Вернуть в готовку» и «Выдан по ошибке» — с причиной', async () => {
    const fetchMock = mockFetch({
      'GET /order/api/kitchen/orders': [ticket(44, 'READY'), ticket(45, 'READY', { rush: true, createdAt: '2026-12-24T10:30:00+06:00' })],
      'GET /order/api/kitchen/orders?status=HANDED_OVER': [ticket(46, 'HANDED_OVER', { handedAt: '2026-12-24T10:40:00+06:00' })],
      'POST /order/api/kitchen/orders/44/rollback': ticket(44, 'COOKING'),
      'POST /order/api/kitchen/orders/46/rollback': ticket(46, 'READY'),
    })
    const user = userEvent.setup()
    renderWithProviders(<KitchenPage />)
    const ready = await screen.findByRole('region', { name: /Готовы/ })
    await within(ready).findByText('F-0145')
    // порядок карточек в колонке: срочная F-0145 раньше F-0144, хотя создана позже
    const numbers = within(ready).getAllByText(/^F-01/).map((el) => el.textContent)
    expect(numbers).toEqual(['F-0145', 'F-0144'])
    const rushCard = within(ready).getByText('F-0145').closest('li') as HTMLElement
    expect(within(rushCard).getByText('Срочно')).toBeInTheDocument()

    const plainCard = within(ready).getByText('F-0144').closest('li') as HTMLElement
    await user.click(within(plainCard).getByRole('button', { name: 'Вернуть в готовку' }))
    const dialog = screen.getByRole('dialog', { name: /Откатить статус F-0144/ })
    await user.type(within(dialog).getByRole('textbox'), 'не тот стол')
    await user.click(within(dialog).getByRole('button', { name: /Сохранить|Подтвердить|Отправить|OK|Готово/ }))
    await waitFor(() => expect(bodyOf(fetchMock, 'POST /order/api/kitchen/orders/44/rollback')).toEqual({ reason: 'не тот стол' }))

    await user.click(screen.getByRole('button', { name: 'Выданы сегодня' }))
    await user.click(await screen.findByRole('button', { name: 'Выдан по ошибке' }))
    const second = screen.getByRole('dialog', { name: /Откатить статус F-0146/ })
    await user.type(within(second).getByRole('textbox'), 'унесли не тому')
    await user.click(within(second).getByRole('button', { name: /Сохранить|Подтвердить|Отправить|OK|Готово/ }))
    await waitFor(() => expect(bodyOf(fetchMock, 'POST /order/api/kitchen/orders/46/rollback')).toEqual({ reason: 'унесли не тому' }))
  })

  it('задержка: +15 мин и причина из быстрых вариантов; причина видна на карточке', async () => {
    const fetchMock = mockFetch({
      'GET /order/api/kitchen/orders': [ticket(43, 'COOKING', { etaMinutes: 10, acceptedAt: new Date().toISOString(), etaReason: 'Много заказов' })],
      'POST /order/api/kitchen/orders/43/delay': ticket(43, 'COOKING', { etaMinutes: 25 }),
    })
    const user = userEvent.setup()
    renderWithProviders(<KitchenPage />)
    expect(await screen.findByText('Задержка: Много заказов')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Задержка' }))
    const dialog = screen.getByRole('dialog', { name: 'Задержка F-0143' })
    expect(within(dialog).getByRole('button', { name: 'Продлить на 10 мин' })).toBeDisabled()
    await user.click(within(dialog).getByRole('button', { name: '+15 мин' }))
    await user.click(within(dialog).getByRole('button', { name: 'Нет ингредиента' }))
    await user.click(within(dialog).getByRole('button', { name: 'Продлить на 15 мин' }))
    expect(bodyOf(fetchMock, 'POST /order/api/kitchen/orders/43/delay')).toEqual({ addMinutes: 15, reason: 'Нет ингредиента' })
  })

  it('планшет цеха: список и «Готово» с ?station=', async () => {
    localStorage.setItem('fc-kitchen-station', 'HOT')
    const fetchMock = mockFetch({
      'GET /order/api/kitchen/orders?station=HOT': [ticket(43, 'COOKING', { etaMinutes: 10 })],
      'POST /order/api/kitchen/orders/43/ready?station=HOT': ticket(43, 'READY'),
    })
    const user = userEvent.setup()
    renderWithProviders(<KitchenPage />)
    await user.click(await screen.findByRole('button', { name: 'Готово' }))
    expect(fetchMock.mock.calls.some(([url]) => url === '/order/api/kitchen/orders/43/ready?station=HOT')).toBe(true)
  })
})

describe('KitchenPage: звук после перезагрузки', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    loginAs({ role: 'COOK', venueId: 1 })
  })
  afterEach(() => vi.unstubAllGlobals())

  it('сохранённый «вкл» без разрешения браузера — баннер, первое касание будит звук', async () => {
    const resume = vi.fn()
    class FakeAudio {
      state = 'suspended'
      resume = () => {
        resume()
        this.state = 'running'
        return Promise.resolve()
      }
    }
    vi.stubGlobal('AudioContext', FakeAudio)
    localStorage.setItem('fc-kitchen-sound', 'on')
    mockFetch({ 'GET /order/api/kitchen/orders': [] })
    renderWithProviders(<KitchenPage />)
    const banner = screen.getByRole('button', { name: /Нажмите, чтобы включить звук/ })
    fireEvent.pointerDown(document.body)
    await waitFor(() => expect(banner).not.toBeInTheDocument())
    expect(resume).toHaveBeenCalled()
  })
})
