import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import { mockFetch, renderWithProviders } from '../../test/staff'
import { useStomp } from '../../ws/useStomp'
import { BoardPage } from './BoardPage'

vi.mock('../../ws/useStomp', () => ({ useStomp: vi.fn() }))

const venue = { venueId: 1, venueName: { kg: 'KESE', ru: 'KESE' } }

describe('BoardPage', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('показывает номера «Готовится» и «Готово» с подписями KG и RU, подписан на /topic/board', async () => {
    mockFetch({ 'GET /order/api/board': { preparing: [{ orderNumber: 'F-0141', ...venue }], ready: [{ orderNumber: 'F-0142', ...venue }] } })
    renderWithProviders(<BoardPage />)
    const ready = await screen.findByRole('region', { name: /^Даяр Готово/ })
    expect(await within(ready).findByText('F-0142')).toBeInTheDocument()
    expect(within(ready).getByText('Готово')).toBeInTheDocument()
    expect(within(screen.getByRole('region', { name: /Даярдалууда/ })).getByText('F-0141')).toBeInTheDocument()
    expect(vi.mocked(useStomp).mock.calls[0][0]).toBe('/topic/board')
  })
})
