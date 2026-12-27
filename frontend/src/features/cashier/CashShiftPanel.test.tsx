import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import i18n from '../../i18n'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { CashShiftPanel } from './CashShiftPanel'

const report = (extra = {}) => ({
  id: 1, cashierId: 50, openedAt: '2026-12-27T09:00:00+06:00', closedAt: null, openingFloat: 1000, cashSales: 940,
  cardSales: 0, qrSales: 0, cashIn: 200, cashOut: 100, expected: 2040, counted: null, discrepancy: null, movements: [],
  ...extra,
})

describe('CashShiftPanel', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    loginAs({ role: 'CASHIER' })
  })
  afterEach(() => vi.unstubAllGlobals())

  it('без смены — открыть с остатком', async () => {
    const fetchMock = mockFetch({
      'GET /order/api/cashier/shift': { current: null, recent: [] },
      'POST /order/api/cashier/shift/open': report(),
    })
    const user = userEvent.setup()
    renderWithProviders(<CashShiftPanel />)
    expect(await screen.findByText(/наличные не принимаются/)).toBeInTheDocument()
    await user.type(screen.getByLabelText('Остаток'), '1000')
    await user.click(screen.getByRole('button', { name: 'Открыть смену' }))
    expect(bodyOf(fetchMock, 'POST /order/api/cashier/shift/open')).toEqual({ openingFloat: '1000' })
  })

  it('изъятие с причиной и закрытие с недостачей', async () => {
    const fetchMock = mockFetch({
      'GET /order/api/cashier/shift': { current: report(), recent: [] },
      'POST /order/api/cashier/shift/movements': report({ cashOut: 200 }),
      'POST /order/api/cashier/shift/close': report({ closedAt: '2026-12-27T21:00:00+06:00', counted: 2000, discrepancy: -40 }),
    })
    const user = userEvent.setup()
    renderWithProviders(<CashShiftPanel />)
    expect(await screen.findByText(/Смена открыта с/)).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Внесение / изъятие' }))
    await user.click(screen.getByRole('button', { name: 'Изъятие' }))
    await user.type(screen.getByLabelText('Сумма'), '100')
    await user.type(screen.getByLabelText('Причина'), 'инкассация')
    await user.click(screen.getByRole('button', { name: 'Сохранить' }))
    expect(bodyOf(fetchMock, 'POST /order/api/cashier/shift/movements')).toEqual({ type: 'OUT', amount: '100', reason: 'инкассация' })

    await user.click(screen.getByRole('button', { name: 'Закрыть смену' }))
    await user.type(screen.getByLabelText('Пересчитано наличных'), '2000')
    await user.click(screen.getByRole('button', { name: 'Закрыть и сверить' }))
    expect(bodyOf(fetchMock, 'POST /order/api/cashier/shift/close')).toEqual({ counted: '2000' })
    expect(await screen.findByText(/Недостача/)).toBeInTheDocument()
  })
})
