import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import i18n from '../../i18n'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { AdminReviewsSection, ManageReviewsPage, ReviewForm, VenueReviews } from './Reviews'

const venueOrder = { id: 31, venueId: 1, venueName: { kg: 'KESE Чайканасы', ru: 'KESE Чайкана' }, status: 'HANDED_OVER', subtotal: '350.00', items: [] } as never
const review = { id: 5, venueOrderId: 31, venueId: 1, stars: 4, text: 'Вкусно', reply: null, hidden: false, createdAt: '2026-12-25T10:00:00+06:00' }

describe('Отзывы', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
  })
  afterEach(() => vi.unstubAllGlobals())

  it('клиент ставит звёзды и пишет отзыв', async () => {
    loginAs({ role: 'CUSTOMER', sub: '77' })
    const fetchMock = mockFetch({ 'POST /order/api/reviews': review })
    const user = userEvent.setup()
    renderWithProviders(<ReviewForm venueOrder={venueOrder} />)
    await user.click(screen.getByRole('button', { name: 'Оценить KESE Чайкана' }))
    expect(screen.getByRole('button', { name: 'Отправить отзыв' })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: '4 из 5' }))
    await user.type(screen.getByLabelText('Отзыв (необязательно)'), ' Вкусно ')
    await user.click(screen.getByRole('button', { name: 'Отправить отзыв' }))

    expect(await screen.findByRole('status')).toHaveTextContent('Спасибо за отзыв!')
    expect(bodyOf(fetchMock, 'POST /order/api/reviews')).toEqual({ venueOrderId: 31, stars: 4, text: 'Вкусно' })
  })

  it('повторный отзыв (409) — сообщение вместо ошибки', async () => {
    loginAs({ role: 'CUSTOMER', sub: '77' })
    vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ type: 'about:blank', title: 'Уже', status: 409 }), { status: 409 })))
    const user = userEvent.setup()
    renderWithProviders(<ReviewForm venueOrder={venueOrder} />)
    await user.click(screen.getByRole('button', { name: 'Оценить KESE Чайкана' }))
    await user.click(screen.getByRole('button', { name: '5 из 5' }))
    await user.click(screen.getByRole('button', { name: 'Отправить отзыв' }))
    expect(await screen.findByRole('status')).toHaveTextContent('Отзыв на этот заказ уже оставлен')
  })

  it('лента точки в меню: звёзды, текст и ответ заведения', async () => {
    mockFetch({ 'GET /order/api/reviews?venueId=1': [{ ...review, reply: 'Спасибо!' }] })
    renderWithProviders(<VenueReviews venueId={1} />)
    expect(await screen.findByRole('heading', { name: 'Отзывы' })).toBeInTheDocument()
    expect(screen.getByLabelText('4 из 5')).toHaveTextContent('★★★★☆')
    expect(screen.getByText(/Спасибо!/)).toBeInTheDocument()
  })

  it('менеджер отвечает на отзыв своей точки', async () => {
    loginAs({ role: 'VENUE_MANAGER', sub: '20', venueId: 1 })
    const fetchMock = mockFetch({
      'GET /order/api/manage/reviews': [review],
      'PUT /order/api/manage/reviews/5/reply': { ...review, reply: 'Спасибо' },
    })
    const user = userEvent.setup()
    renderWithProviders(<ManageReviewsPage tabs={null} />)
    await user.type(await screen.findByLabelText('Ответ заведения'), 'Спасибо')
    await user.click(screen.getByRole('button', { name: 'Ответить' }))
    await vi.waitFor(() => expect(bodyOf(fetchMock, 'PUT /order/api/manage/reviews/5/reply')).toEqual({ reply: 'Спасибо' }))
  })

  it('админ скрывает отзыв выбранной точки', async () => {
    loginAs({ role: 'ADMIN', sub: '1' })
    const fetchMock = mockFetch({
      'GET /core/api/admin/venues': [{ id: 1, slug: 'kese', name: { kg: 'KESE', ru: 'KESE' } }],
      'GET /order/api/admin/reviews?venueId=1': [review],
      'PATCH /order/api/admin/reviews/5/hidden': { ...review, hidden: true },
    })
    const user = userEvent.setup()
    renderWithProviders(<AdminReviewsSection />)
    const card = (await screen.findByText('Вкусно')).closest('li')!
    await user.click(within(card).getByRole('button', { name: 'Скрыть' }))
    await vi.waitFor(() => expect(bodyOf(fetchMock, 'PATCH /order/api/admin/reviews/5/hidden')).toEqual({ hidden: true }))
  })
})
