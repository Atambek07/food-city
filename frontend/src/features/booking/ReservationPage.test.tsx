import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import i18n from '../../i18n'
import { mockFetch, renderWithProviders } from '../../test/staff'
import { ReservationPage } from './ReservationPage'

const res = (patch: Record<string, unknown> = {}) => ({
  id: 5, publicToken: 'tok', hallId: 20, zoneId: 7, startsAt: '2026-12-27T19:00:00+06:00', endsAt: '2026-12-27T21:00:00+06:00', guests: 12,
  name: 'Айбек', phone: '+996 *** ** 56', status: 'PENDING', createdAt: '2026-12-22T13:40:00+06:00', version: 0,
  deposit: { amount: '6000.00', paymentId: 55, status: 'PAID' }, ...patch,
})
const page = () => renderWithProviders(<Routes><Route path="/b/:token" element={<ReservationPage />} /></Routes>, '/b/tok')

describe('ReservationPage', () => {
  beforeEach(async () => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2026-12-24T15:10:00+06:00'))
    await i18n.changeLanguage('ru')
  })
  afterEach(() => {
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  it('гость видит номер стола или название зоны', async () => {
    mockFetch({ 'GET /core/api/reservations/tok': res({ zoneId: null, tableId: 3, tableNumber: '2-05' }) })
    const { unmount } = page()
    expect(await screen.findByText('Стол 2-05 · Гостей: 12')).toBeInTheDocument()
    unmount()
    mockFetch({ 'GET /core/api/reservations/tok': res({ zoneName: { kg: 'Терраса', ru: 'Терраса' } }) })
    page()
    expect(await screen.findByText('Зона «Терраса» · Гостей: 12')).toBeInTheDocument()
  })

  it('ждёт подтверждения: шапка, этапы, Telegram, отмена с возвратом депозита', async () => {
    const fetchMock = mockFetch({
      'GET /core/api/reservations/tok': res(),
      'GET /core/api/reservations/tok/telegram-link': { url: 'https://t.me/foodcity_bot?start=r_tok' },
      'POST /core/api/reservations/tok/cancel': res({ status: 'CANCELLED', cancelReason: 'Отменено гостем', deposit: { amount: '6000.00', paymentId: 55, status: 'REFUNDED' } }),
    })
    const user = userEvent.setup()
    page()
    const heading = await screen.findByRole('heading', { level: 1 })
    expect(heading).toHaveTextContent('19:00–21:00')
    expect(screen.getByText('Зона · Гостей: 12')).toBeInTheDocument()
    expect(screen.getByText(/Депозит 6000 сом оплачен/)).toHaveTextContent('готово')
    expect(screen.getByText(/Подтверждение кассира/)).toHaveTextContent('сейчас')
    expect(await screen.findByRole('link', { name: 'Уведомить в Telegram' })).toHaveAttribute('href', 'https://t.me/foodcity_bot?start=r_tok')
    expect(screen.getByRole('link', { name: 'В календарь' }).getAttribute('href')).toMatch(/^data:text\/calendar/)
    expect(screen.getByText(/депозит вернём полностью/)).toHaveTextContent('До 26 декабря 19:00')

    await user.click(screen.getByRole('button', { name: 'Отменить бронь' }))
    const dialog = screen.getByRole('dialog', { name: 'Отменить бронь?' })
    expect(dialog).toHaveTextContent('Депозит 6000 сом вернём полностью.')
    await user.click(within(dialog).getByRole('button', { name: 'Да, отменить' }))
    expect(await screen.findByRole('heading', { name: 'Бронь отменена' })).toBeInTheDocument()
    expect(screen.getByText('Причина: Отменено гостем')).toBeInTheDocument()
    expect(screen.getByText(/6000 сом — вернули/)).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/core/api/reservations/tok/cancel', expect.objectContaining({ method: 'POST' }))
  })

  it('меньше 24 ч до начала — предупреждаем, что депозит не вернётся', async () => {
    mockFetch({ 'GET /core/api/reservations/tok': res({ status: 'CONFIRMED', startsAt: '2026-12-25T10:00:00+06:00', endsAt: '2026-12-25T12:00:00+06:00' }) })
    const user = userEvent.setup()
    page()
    expect(await screen.findByText('До начала меньше 24 ч — депозит не вернётся')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Отменить бронь' }))
    expect(screen.getByRole('dialog')).toHaveTextContent('депозит 6000 сом не вернётся')
  })

  it('ждёт депозит: кнопка оплаты; бот не настроен (503) — без Telegram', async () => {
    mockFetch({ 'GET /core/api/reservations/tok': res({ status: 'AWAITING_DEPOSIT', deposit: { amount: '6000.00', paymentId: 55, status: 'UNPAID' } }) })
    page()
    expect(await screen.findByRole('link', { name: 'Оплатить депозит 6000 сом' })).toHaveAttribute('href', '/pay/55?token=tok&kind=reservation')
    expect(screen.queryByRole('link', { name: 'Уведомить в Telegram' })).not.toBeInTheDocument()
  })

  it('не пришли: депозит не возвращается, «Забронировать снова» с теми же гостями', async () => {
    mockFetch({ 'GET /core/api/reservations/tok': res({ status: 'NO_SHOW' }) })
    page()
    expect(await screen.findByRole('heading', { name: 'Бронь снята' })).toBeInTheDocument()
    expect(screen.getByText(/Мы ждали 30 минут/)).toBeInTheDocument()
    expect(screen.getByText(/6000 сом — не возвращается/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Забронировать снова' })).toHaveAttribute('href', '/booking?guests=12&duration=2')
    expect(screen.queryByRole('button', { name: 'Отменить бронь' })).not.toBeInTheDocument()
  })
})
