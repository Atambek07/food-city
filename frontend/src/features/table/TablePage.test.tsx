import { describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { bodyOf, mockFetch, renderWithProviders } from '../../test/staff'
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
    // стол ещё не открыт официантом — вызывать некого
    expect(await screen.findByRole('heading', { name: 'Официант скоро подойдёт' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Позвать официанта' })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('link', { name: 'Открыть меню' }))
    expect(screen.getByText('главная')).toBeInTheDocument()
  })

  it('нет связи с сервисом заказов — гость видит это и повтор, а не пустое место вместо кнопки вызова', async () => {
    const fetch = mockFetch({ 'GET /core/api/tables/qr-abc': table })
    vi.stubGlobal('fetch', vi.fn(async (url: string, init?: RequestInit) =>
      url.startsWith('/order/') ? new Response(JSON.stringify({ title: 'сбой', status: 503 }), { status: 503 }) : fetch(url, init)))
    renderAt('/t/qr-abc')
    expect(await screen.findByRole('heading', { name: 'Нет связи с залом' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Повторить' })).toBeInTheDocument()
  })

  it('недействительный QR — понятный текст и выход на главную, старый стол забыт', async () => {
    useTable.getState().setTable({ qrToken: 'old', number: '2-01', hallName: { kg: '', ru: '2 этаж' } })
    mockFetch({})
    renderAt('/t/bad')
    expect(await screen.findByRole('heading', { name: 'Этот QR больше не работает' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'На главную' })).toBeInTheDocument()
    expect(useTable.getState().table).toBeNull()
  })

  it('R7: гость видит этапы блюд, зовёт официанта и оставляет пожелание без входа', async () => {
    const visit = {
      token: 'vt', tableNumber: '1-07', status: 'SERVING', openedAt: '2026-12-28T13:00:00Z', total: '900.00', amountDue: '900.00',
      items: [
        { id: 1, name: { kg: 'Палоо', ru: 'Плов' }, qty: 2, lineTotal: '700.00', status: 'COOKING', etaAt: '2026-12-28T13:40:00Z', course: 0 },
        { id: 2, name: { kg: 'Чай', ru: 'Чай' }, qty: 1, lineTotal: '200.00', status: 'SERVED', etaAt: null, course: 0 },
      ],
      calls: [],
    }
    const called = { ...visit, calls: [{ id: 5, type: 'GUEST_CALL', status: 'OPEN', createdAt: '2026-12-28T13:42:00Z', text: null }] }
    const fetch = mockFetch({
      'GET /core/api/tables/qr-abc': table,
      'GET /order/api/guest/tables/qr-abc': visit,
      'POST /order/api/guest/visits/vt/requests': called,
    })
    renderAt('/t/qr-abc')
    expect(await screen.findByRole('heading', { name: 'Ваш заказ' })).toBeInTheDocument()
    expect(screen.getByText(/Готовится · ≈ к 19:40/)).toBeInTheDocument()
    expect(screen.getByText('Подано')).toBeInTheDocument()
    expect(screen.getByText('К оплате')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Позвать официанта' }))
    expect(await screen.findByText('Вызов отправлен · 19:42')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Позвать официанта' })).not.toBeInTheDocument()
    expect(bodyOf(fetch, 'POST /order/api/guest/visits/vt/requests')).toEqual({ type: 'GUEST_CALL' })
    const post = fetch.mock.calls.find(([url, init]) => init?.method === 'POST' && url === '/order/api/guest/visits/vt/requests')
    expect(new Headers(post?.[1]?.headers).has('Authorization')).toBe(false)

    await userEvent.click(screen.getByRole('button', { name: 'Оставить пожелание' }))
    await userEvent.type(screen.getByRole('textbox', { name: 'Ваше пожелание' }), 'без лука')
    await userEvent.click(screen.getByRole('button', { name: 'Отправить' }))
    expect(await screen.findByText('Пожелание передано официанту')).toBeInTheDocument()
    expect(fetch.mock.calls.filter(([, init]) => init?.method === 'POST').map(([, init]) => JSON.parse(init!.body as string)))
      .toContainEqual({ type: 'GUEST_WISH', text: 'без лука' })
  })
})
