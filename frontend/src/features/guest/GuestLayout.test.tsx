import { afterEach, describe, expect, it, vi } from 'vitest'
import { act, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { mockFetch, renderWithProviders } from '../../test/staff'
import { useCart } from '../../stores/cart'
import { useTable } from '../../stores/table'
import { GuestLayout } from './GuestLayout'

const venues = [{ id: 1, slug: 'kese', name: { kg: 'KESE Чайканасы', ru: 'KESE Чайкана' }, isPaused: false, isOpenNow: false, sortOrder: 1, ratingAvg: 0, ratingCount: 0, hours: [] }]

function renderLayout() {
  return renderWithProviders(
    <Routes>
      <Route element={<GuestLayout />}>
        <Route path="/" element={<p>главная</p>} />
        <Route path="/v/:slug" element={<p>меню точки</p>} />
      </Route>
    </Routes>,
  )
}

describe('GuestLayout и бургер-меню', () => {
  afterEach(() => vi.restoreAllMocks())

  it('вне стола: в шапке корзина со счётчиком', () => {
    mockFetch({ 'GET /core/api/venues': venues })
    useCart.getState().add({ venueSlug: 'kese', dishId: 1, name: { kg: 'Палоо', ru: 'Плов' }, optionIds: [], optionNames: [], unitCents: 35000 })
    renderLayout()
    expect(screen.getByRole('link', { name: 'Корзина: 1 шт.' })).toHaveAttribute('href', '/cart')
  })

  it('за столом: плашка стола и нет корзины; бургер открывает меню с точками и закрывается переходом', async () => {
    mockFetch({ 'GET /core/api/venues': venues })
    useCart.getState().add({ venueSlug: 'kese', dishId: 1, name: { kg: 'Палоо', ru: 'Плов' }, optionIds: [], optionNames: [], unitCents: 35000 })
    useTable.getState().setTable({ qrToken: 'q', number: '1-07', hallName: { kg: '1-кабат', ru: '1 этаж' } })
    renderLayout()
    // за столом заказ принимает официант (решение 29.12)
    expect(screen.queryByRole('link', { name: 'Корзина: 1 шт.' })).not.toBeInTheDocument()
    expect(screen.getByText('Стол 1-07 · 1 этаж')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Сменить язык: KG' })).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Открыть меню' }))
    const menu = screen.getByRole('dialog', { name: 'Меню' })
    expect(menu).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Главная' })).toHaveAttribute('aria-current', 'page')
    expect(screen.queryByRole('link', { name: 'Корзина' })).not.toBeInTheDocument()
    await userEvent.click(await screen.findByRole('link', { name: /KESE Чайкана/ }))
    expect(screen.getByText('меню точки')).toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Открыть меню' }))
    await userEvent.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('без сети — баннер', () => {
    mockFetch({})
    vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false)
    renderLayout()
    act(() => void window.dispatchEvent(new Event('offline')))
    expect(screen.getByRole('status')).toHaveTextContent('Нет связи')
  })
})
