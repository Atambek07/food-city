import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import i18n from '../../i18n'
import { loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { CashRegisterPicker, withRegister } from './cashRegister'

describe('выбор кассы для наличных', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    loginAs({ role: 'WAITER' })
    localStorage.removeItem('fc.cashRegister')
  })
  afterEach(() => vi.unstubAllGlobals())

  it('несколько касс — официант выбирает, наличные уходят в выбранную', async () => {
    mockFetch({ 'GET /order/api/staff/cash-registers': [{ id: 1, cashierId: 50, cashierName: 'Айгуль' }, { id: 2, cashierId: 51, cashierName: null }] })
    const user = userEvent.setup()
    renderWithProviders(<CashRegisterPicker />)
    const select = await screen.findByLabelText('Наличные несу в')
    expect(screen.getByRole('option', { name: 'Касса №2' })).toBeInTheDocument()
    await user.selectOptions(select, '2')
    expect(withRegister({ method: 'CASH' })).toEqual({ method: 'CASH', cashShiftId: 2 })
    expect(withRegister({ method: 'CARD' })).toEqual({ method: 'CARD' })
  })

  it('касс нет — предупреждение', async () => {
    mockFetch({ 'GET /order/api/staff/cash-registers': [] })
    renderWithProviders(<CashRegisterPicker />)
    expect(await screen.findByText(/Касса закрыта/)).toBeInTheDocument()
  })
})
