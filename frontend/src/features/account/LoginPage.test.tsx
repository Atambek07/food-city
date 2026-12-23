import { afterEach, describe, expect, it } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { bodyOf, fakeJwt, mockFetch, renderWithProviders } from '../../test/staff'
import { useAuth } from '../../stores/auth'
import { LoginPage } from './LoginPage'

function renderLogin(path = '/login') {
  return renderWithProviders(<Routes><Route path="/login" element={<LoginPage />} /><Route path="/me" element={<p>кабинет</p>} /><Route path="/checkout" element={<p>оформление</p>} /></Routes>, path)
}

describe('LoginPage', () => {
  afterEach(() => useAuth.getState().logout())

  it('вход по телефону и паролю, возврат по ?next=', async () => {
    const access = fakeJwt({ role: 'CUSTOMER' })
    const fetch = mockFetch({ 'POST /core/api/auth/login': { accessToken: access, refreshToken: 'r', expiresIn: 900, user: { id: 1, phone: '+996555123456', name: 'Айбек', role: 'CUSTOMER', active: true } } })
    renderLogin('/login?next=/checkout')
    await userEvent.type(screen.getByLabelText('Телефон'), '555123456')
    await userEvent.type(screen.getByLabelText('Пароль'), 'secret123')
    await userEvent.click(screen.getByRole('button', { name: 'Войти' }))
    expect(await screen.findByText('оформление')).toBeInTheDocument()
    expect(bodyOf(fetch, 'POST /core/api/auth/login')).toEqual({ phone: '+996555123456', password: 'secret123' })
    expect(useAuth.getState().accessToken).toBe(access)
  })

  it('неверный пароль — одна общая ошибка', async () => {
    const fn = mockFetch({})
    fn.mockResolvedValueOnce(new Response(JSON.stringify({ type: '/problems/unauthorized', title: 'Unauthorized', status: 401, detail: 'Bad credentials' }), { status: 401 }))
    renderLogin()
    await userEvent.type(screen.getByLabelText('Телефон'), '555123456')
    await userEvent.type(screen.getByLabelText('Пароль'), 'x')
    await userEvent.click(screen.getByRole('button', { name: 'Войти' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Неверный телефон или пароль')
  })
})
