import { describe, expect, it } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { mockFetch, renderWithProviders } from '../../test/staff'
import { useTable } from '../../stores/table'
import { TablePage } from './TablePage'

const table = { id: 7, number: '1-07', capacity: 4, hall: { id: 1, name: { kg: '1-кабат', ru: '1 этаж' }, floor: 1, bookable: false } }

function renderAt(path: string) {
  return renderWithProviders(
    <Routes>
      <Route path="/t/:tableToken" element={<TablePage />} />
      <Route path="/" element={<p>главная</p>} />
    </Routes>,
    path,
  )
}

describe('TablePage', () => {
  it('показывает стол из QR, запоминает его и ведёт в меню', async () => {
    const fetch = mockFetch({ 'GET /core/api/tables/qr-abc': table })
    renderAt('/t/qr-abc')
    expect(await screen.findByRole('heading', { name: '1-07' })).toBeInTheDocument()
    expect(useTable.getState().table).toEqual({ qrToken: 'qr-abc', number: '1-07', hallName: table.hall.name })
    // публичный вызов — без Authorization
    expect(new Headers(fetch.mock.calls[0][1]?.headers).has('Authorization')).toBe(false)
    await userEvent.click(screen.getByRole('link', { name: 'Открыть меню' }))
    expect(screen.getByText('главная')).toBeInTheDocument()
  })

  it('недействительный QR — понятный текст и выход на главную, старый стол забыт', async () => {
    useTable.getState().setTable({ qrToken: 'old', number: '2-01', hallName: { kg: '', ru: '2 этаж' } })
    mockFetch({})
    renderAt('/t/bad')
    expect(await screen.findByRole('heading', { name: 'Этот QR больше не работает' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'На главную' })).toBeInTheDocument()
    expect(useTable.getState().table).toBeNull()
  })
})
