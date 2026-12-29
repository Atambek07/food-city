import { describe, expect, it } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { mockFetch, renderWithProviders } from '../../test/staff'
import { HomePage } from './HomePage'

const allWeek = (open: string, close: string) => [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, openTime: open, closeTime: close }))
const venues = [
  { id: 1, slug: 'kese', name: { kg: 'KESE Чайканасы', ru: 'KESE Чайкана' }, isPaused: false, isOpenNow: true, sortOrder: 1, ratingAvg: 4.8, ratingCount: 12, hours: allWeek('00:00', '24:00') },
  { id: 2, slug: 'tez', name: { kg: 'Tez Tez Pizza', ru: 'Tez Tez Pizza' }, isPaused: false, isOpenNow: true, sortOrder: 2, ratingAvg: 0, ratingCount: 0, hours: allWeek('10:00', '24:00') },
  { id: 3, slug: 'drinks', name: { kg: 'Суусундуктар', ru: 'Напитки' }, isPaused: true, isOpenNow: false, sortOrder: 3, ratingAvg: 0, ratingCount: 0, hours: [] },
]

describe('HomePage', () => {
  it('точки с часами и рейтингом, переход в меню точки', async () => {
    mockFetch({ 'GET /core/api/venues': venues })
    renderWithProviders(<Routes><Route path="/" element={<HomePage />} /><Route path="/v/:slug" element={<p>меню</p>} /></Routes>)
    const kese = await screen.findByRole('link', { name: /KESE Чайкана/ })
    expect(kese).toHaveTextContent('Круглосуточно · ★ 4.8')
    expect(screen.getByRole('link', { name: /Tez Tez Pizza/ })).toHaveTextContent('Открыто до 00:00')
    expect(screen.getByRole('link', { name: /Напитки/ })).toHaveTextContent('Временно закрыто')
    expect(screen.getByText('100 % халал · самый большой халал фуд-холл в городе')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Бронь стола/ })).toHaveAttribute('href', '/booking')
    // корзина пуста — «Оформить доставку» не ведёт в «Корзина пуста»
    expect(screen.queryByRole('link', { name: 'Оформить доставку' })).not.toBeInTheDocument()
    await userEvent.click(kese)
    expect(screen.getByText('меню')).toBeInTheDocument()
  })
})
