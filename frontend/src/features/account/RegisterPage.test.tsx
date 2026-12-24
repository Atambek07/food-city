import { afterEach, describe, expect, it } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { bodyOf, fakeJwt, mockFetch, renderWithProviders } from '../../test/staff'
import { useAuth } from '../../stores/auth'
import { RegisterPage } from './RegisterPage'

describe('RegisterPage', () => {
  afterEach(() => useAuth.getState().logout())

  it('без согласия кнопка неактивна; регистрация — сразу вход и кабинет', async () => {
    const access = fakeJwt({ role: 'CUSTOMER' })
    const fetch = mockFetch({ 'POST /core/api/auth/register': { accessToken: access, refreshToken: 'r', expiresIn: 900, user: { id: 1, phone: '+996555123456', name: 'Айбек', role: 'CUSTOMER', active: true } } })
    renderWithProviders(<Routes><Route path="/register" element={<RegisterPage />} /><Route path="/me" element={<p>кабинет</p>} /></Routes>, '/register')
    await userEvent.type(screen.getByLabelText('Имя'), 'Айбек')
    await userEvent.type(screen.getByLabelText('Телефон'), '555123456')
    await userEvent.type(screen.getByLabelText(/Пароль/), 'secret123')
    const submit = screen.getByRole('button', { name: 'Зарегистрироваться' })
    expect(submit).toBeDisabled()
    await userEvent.click(screen.getByRole('checkbox', { name: /согласен/ }))
    await userEvent.click(submit)
    expect(await screen.findByText('кабинет')).toBeInTheDocument()
    expect(bodyOf(fetch, 'POST /core/api/auth/register')).toEqual({ name: 'Айбек', phone: '+996555123456', email: null, password: 'secret123', lang: 'ru' })
    expect(useAuth.getState().accessToken).toBe(access)
  })
})
