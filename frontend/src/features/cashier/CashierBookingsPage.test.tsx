import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import i18n from '../../i18n'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { CashierBookingsPage } from './CashierBookingsPage'

vi.mock('../../ws/useStomp', () => ({ useStomp: vi.fn() }))

const LIST = 'GET /core/api/cashier/reservations?date=2026-12-24'
const res = (id: number, status: string, start: string, patch: Record<string, unknown> = {}) => ({
  id, publicToken: `t${id}`, hallId: 20, tableId: id, startsAt: `2026-12-24T${start}:00+06:00`, endsAt: '2026-12-24T23:00:00+06:00', guests: 4,
  name: `Гость${id}`, phone: `+9965551234${id}`, status, createdAt: '2026-12-23T10:00:00+06:00', version: 0, ...patch,
})

describe('CashierBookingsPage', () => {
  beforeEach(async () => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2026-12-24T15:10:00+06:00'))
    await i18n.changeLanguage('ru')
    loginAs({ role: 'CASHIER' })
  })
  afterEach(() => {
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  it('опоздавшие сверху, маска телефона в списке, счётчик заявок; подтверждение и «Гости пришли»', async () => {
    const fetchMock = mockFetch({
      [LIST]: [
        res(17, 'PENDING', '16:00', { occasion: 'день рождения', comment: 'Нужен детский стульчик', preorderToken: 'pre' }),
        res(42, 'CONFIRMED', '14:52', { tableNumber: '1-05' }),
        res(64, 'AWAITING_DEPOSIT', '18:00', { zoneId: 7, tableId: null, zoneName: { kg: 'Банкет', ru: 'Банкет' }, deposit: { amount: '4000.00', paymentId: 9, status: 'UNPAID' } }),
      ],
      'POST /core/api/cashier/reservations/17/confirm': res(17, 'CONFIRMED', '16:00'),
      'POST /core/api/cashier/reservations/42/seat': res(42, 'SEATED', '14:52'),
    })
    const user = userEvent.setup()
    renderWithProviders(<CashierBookingsPage />)
    expect(await screen.findByRole('link', { name: 'Брони · 1' })).toHaveAttribute('href', '/cashier/bookings')
    const rows = screen.getAllByRole('row').slice(1)
    expect(rows[0]).toHaveTextContent('Опаздывают 18 мин')
    expect(rows[0]).toHaveTextContent('Стол 1-05') // номер с таблички, а не id
    expect(rows[1]).toHaveTextContent('стол #17') // стол удалён — остаётся id
    expect(rows[1]).toHaveTextContent('Гость17, +996 *** 17')
    expect(rows[2]).toHaveTextContent('зона «Банкет»')
    expect(rows[2]).toHaveTextContent('Ждёт депозит')

    await user.click(within(rows[1]).getByRole('button'))
    const card = screen.getByRole('article')
    expect(card).toHaveTextContent('+996555123417')
    expect(card).toHaveTextContent('4 · повод: день рождения')
    expect(card).toHaveTextContent('«Нужен детский стульчик»')
    expect(within(card).getByRole('link', { name: 'открыть заказ' })).toHaveAttribute('href', '/o/pre')
    expect(card).toHaveTextContent('не нужен')
    await user.click(within(card).getByRole('button', { name: 'Подтвердить' }))
    expect(fetchMock).toHaveBeenCalledWith('/core/api/cashier/reservations/17/confirm', expect.objectContaining({ method: 'POST' }))

    await user.click(within(rows[0]).getByRole('button'))
    expect(within(screen.getByRole('article')).getByRole('button', { name: 'Не пришли' })).toBeInTheDocument()
    await user.click(within(screen.getByRole('article')).getByRole('button', { name: 'Гости пришли' }))
    expect(fetchMock).toHaveBeenCalledWith('/core/api/cashier/reservations/42/seat', expect.objectContaining({ method: 'POST' }))
  })

  it('ждёт депозит — без «Подтвердить»; отклонить только с причиной', async () => {
    const fetchMock = mockFetch({
      [LIST]: [res(64, 'AWAITING_DEPOSIT', '18:00', { deposit: { amount: '4000.00', paymentId: 9, status: 'UNPAID' } })],
      'POST /core/api/cashier/reservations/64/cancel': res(64, 'CANCELLED', '18:00'),
    })
    const user = userEvent.setup()
    renderWithProviders(<CashierBookingsPage />)
    await user.click(within((await screen.findAllByRole('row'))[1]).getByRole('button'))
    const card = screen.getByRole('article')
    expect(within(card).queryByRole('button', { name: 'Подтвердить' })).not.toBeInTheDocument()
    expect(card).toHaveTextContent('Подтвердить можно только после оплаты депозита.')
    expect(card).toHaveTextContent('4000 сом · не оплачен')
    await user.click(within(card).getByRole('button', { name: 'Отклонить…' }))
    const dialog = screen.getByRole('dialog', { name: 'Отклонить бронь: Гость64' })
    expect(within(dialog).getByRole('button', { name: 'Подтвердить' })).toBeDisabled()
    await user.type(within(dialog).getByRole('textbox'), 'Нет свободного стола')
    await user.click(within(dialog).getByRole('button', { name: 'Подтвердить' }))
    expect(bodyOf(fetchMock, 'POST /core/api/cashier/reservations/64/cancel')).toEqual({ reason: 'Нет свободного стола' })
  })
})
