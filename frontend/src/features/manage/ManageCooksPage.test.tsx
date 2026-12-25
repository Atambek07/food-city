import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import i18n from '../../i18n'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { ManageCooksPage, ManagerTabs } from './ManageCooksPage'

const cooks = [{ id: 8, phone: '+996700000002', name: 'Бакыт', role: 'COOK', venueId: 1, active: true, lang: 'kg' }]

describe('ManageCooksPage', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    loginAs({ role: 'VENUE_MANAGER', sub: '5', venueId: 1 })
  })
  afterEach(() => vi.unstubAllGlobals())

  it('добавляет повара без роли и точки в теле, удаления нет', async () => {
    const fetchMock = mockFetch({
      'GET /core/api/manage/cooks': cooks,
      'POST /core/api/manage/cooks': { ...cooks[0], id: 9 },
    })
    const user = userEvent.setup()
    renderWithProviders(<ManageCooksPage />, '/manage/cooks')
    const row = (await screen.findByText('Бакыт')).closest('tr')!
    expect(within(row).queryByRole('button', { name: 'Удалить' })).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Добавить' }))
    const form = screen.getByRole('form', { name: 'Добавить' })
    await user.type(within(form).getByLabelText('Имя'), 'Айгуль')
    await user.type(within(form).getByLabelText('Телефон'), '700000003')
    await user.type(within(form).getByLabelText('Пароль'), 'secret123')
    await user.click(within(form).getByRole('button', { name: 'Сохранить' }))
    expect(bodyOf(fetchMock, 'POST /core/api/manage/cooks')).toEqual({
      name: 'Айгуль', phone: '+996700000003', email: null, password: 'secret123', active: true, lang: 'ru',
    })
  })

  it('отключает повара, пароль не меняет', async () => {
    const fetchMock = mockFetch({
      'GET /core/api/manage/cooks': cooks,
      'PUT /core/api/manage/cooks/8': { ...cooks[0], active: false },
    })
    const user = userEvent.setup()
    renderWithProviders(<ManageCooksPage />, '/manage/cooks')
    await user.click(await screen.findByRole('button', { name: 'Изменить' }))
    await user.click(screen.getByLabelText('Активен'))
    await user.click(screen.getByRole('button', { name: 'Сохранить' }))
    expect(bodyOf(fetchMock, 'PUT /core/api/manage/cooks/8')).toEqual({
      name: 'Бакыт', phone: '+996700000002', email: null, password: null, active: false, lang: 'kg',
    })
  })

  it('вкладки «Кухня | Повара» только у менеджера', () => {
    const { unmount } = render(<MemoryRouter><ManagerTabs /></MemoryRouter>)
    expect(screen.getByRole('link', { name: 'Повара' })).toHaveAttribute('href', '/manage/cooks')
    unmount()
    loginAs({ role: 'COOK', sub: '6', venueId: 1 })
    render(<MemoryRouter><ManagerTabs /></MemoryRouter>)
    expect(screen.queryByRole('link', { name: 'Повара' })).not.toBeInTheDocument()
  })
})
