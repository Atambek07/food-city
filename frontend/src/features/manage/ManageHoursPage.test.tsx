import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import i18n from '../../i18n'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { ManageHoursPage, toForm, toRequest } from './ManageHoursPage'

describe('ManageHoursPage (AT-13b, BK-08)', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    loginAs({ role: 'VENUE_MANAGER', sub: '5', venueId: 2 })
  })
  afterEach(() => vi.unstubAllGlobals())

  it('неделя: дня нет — выходной; в запрос уходят только рабочие дни', () => {
    const week = toForm([{ dayOfWeek: 1, openTime: '10:00', closeTime: '24:00' }])
    expect(week[0]).toEqual({ dayOfWeek: 1, open: true, openTime: '10:00', closeTime: '24:00' })
    expect(week[6].open).toBe(false)
    expect(toRequest(week)).toEqual([{ dayOfWeek: 1, openTime: '10:00', closeTime: '24:00' }])
  })

  it('«Круглосуточно» → PUT 7 дней 00:00–24:00 своей точки', async () => {
    const fetchMock = mockFetch({
      'GET /core/api/venues': [{ id: 2, slug: 'tez', hours: [] }],
      'PUT /core/api/manage/venues/2/hours': [],
    })
    const user = userEvent.setup()
    renderWithProviders(<ManageHoursPage />, '/manage/hours')
    await user.click(await screen.findByRole('button', { name: 'Круглосуточно, без выходных' }))
    await user.click(screen.getByRole('button', { name: 'Сохранить' }))
    const body = bodyOf(fetchMock, 'PUT /core/api/manage/venues/2/hours') as unknown[]
    expect(body).toHaveLength(7)
    expect(body[6]).toEqual({ dayOfWeek: 7, openTime: '00:00', closeTime: '24:00' })
    expect(await screen.findByRole('status')).toHaveTextContent('Часы сохранены')
  })
})
