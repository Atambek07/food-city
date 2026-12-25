import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import i18n from '../../i18n'
import { bishkekParts } from '../../components/bishkekTime'
import { loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { ManageReportPage } from './ManageReportPage'

describe('ManageReportPage (AT-13b)', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    loginAs({ role: 'VENUE_MANAGER', sub: '21', venueId: 1 })
  })
  afterEach(() => vi.unstubAllGlobals())

  it('отчёт своей точки идёт в /api/manage/reports, заполняемости брони нет', async () => {
    const today = bishkekParts().date
    const fetchMock = mockFetch({
      [`GET /order/api/manage/reports/revenue?from=${today.slice(0, 8)}01&to=${today}&groupBy=day`]: { columns: ['date', 'orders', 'revenue'], rows: [['2026-12-25', '3', '2100.00']] },
    })
    renderWithProviders(<ManageReportPage />, '/manage/report')
    expect(await screen.findByText('2100.00')).toBeInTheDocument()
    expect(fetchMock.mock.calls.every(([url]) => !String(url).includes('/admin/'))).toBe(true)
    expect(screen.queryByRole('option', { name: /брон/i })).not.toBeInTheDocument()
  })
})
