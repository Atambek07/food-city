import { beforeEach, describe, expect, it, vi } from 'vitest'
import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { mockFetch, renderWithProviders } from '../../test/staff'
import { StatusPage } from './StatusPage'

const ws = vi.hoisted(() => ({ calls: [] as { topic: string | null; onMessage: (p: unknown) => void; options: Record<string, unknown> }[] }))
vi.mock('../../ws/useStomp', () => ({
  useStomp: (topic: string | null, onMessage: (p: unknown) => void, options: Record<string, unknown>) => void ws.calls.push({ topic, onMessage, options }),
}))

const item = (ru: string, qty = 1) => ({ id: 1, dishId: 1, name: { kg: ru, ru }, unitPrice: '100.00', qty, lineTotal: '100.00', modifiers: [] })
const vo = (id: number, ru: string, status: string, extra: Record<string, unknown> = {}) => ({ id, venueId: id, venueName: { kg: ru, ru }, status, subtotal: '420.00', items: [item('Плов', 2)], ...extra })
const order = (patch: Record<string, unknown>) => ({
  id: 1, number: 'F-0142', publicToken: 'tok', type: 'DINE_IN', status: 'ACTIVE', paymentMethod: 'ONLINE', paymentStatus: 'PAID', paymentId: 9001,
  phone: '+996 *** ** 56', tableNumber: '1-07', serveToTable: true, subtotal: '840.00', discount: '0.00', pointsUsed: '0.00', deliveryFee: '0.00', total: '840.00', lang: 'ru',
  createdAt: '2026-12-24T12:00:00+06:00', venueOrders: [], ...patch,
})

function renderStatus() {
  return renderWithProviders(<Routes><Route path="/o/:token" element={<StatusPage />} /></Routes>, '/o/tok')
}

describe('StatusPage', () => {
  beforeEach(() => {
    ws.calls = []
  })

  it('карточка на точку с ETA, обновление по WS, кнопка Telegram; частичная отмена — возврат', async () => {
    mockFetch({
      'GET /order/api/orders/tok': order({ venueOrders: [vo(1, 'KESE', 'COOKING', { etaMinutes: 12 }), vo(2, 'TEZ TEZ', 'NEW')] }),
      'GET /order/api/orders/tok/telegram-link': { url: 'https://t.me/foodcity_bot?start=tok' },
    })
    renderStatus()
    expect(await screen.findByRole('heading', { name: 'F-0142' })).toBeInTheDocument()
    expect(screen.getByText('Оплачен · Стол 1-07')).toBeInTheDocument()
    expect(screen.getByText('KESE').closest('li')).toHaveTextContent('Готовится · ~12 мин')
    expect(screen.getByText('KESE').closest('li')).toHaveTextContent('Плов ×2')
    expect(await screen.findByRole('link', { name: 'Уведомления в Telegram' })).toHaveAttribute('href', 'https://t.me/foodcity_bot?start=tok')
    expect(screen.queryByRole('button', { name: 'Отменить заказ' })).not.toBeInTheDocument()

    const sub = ws.calls.at(-1)!
    expect(sub.topic).toBe('/topic/orders/tok')
    act(() => sub.onMessage(order({ venueOrders: [vo(1, 'KESE', 'READY'), vo(2, 'TEZ TEZ', 'CANCELLED')] })))
    await waitFor(() => expect(screen.getByText('KESE').closest('li')).toHaveTextContent('Готово'))
    expect(screen.getByText('TEZ TEZ').closest('li')).toHaveTextContent('Отменён')
    expect(screen.getByRole('status')).toHaveTextContent('Возврат 420 сом')
  })

  it('пока кухня не приняла — гость отменяет заказ с подтверждением; бот не настроен — кнопки Telegram нет', async () => {
    const fetch = mockFetch({
      'GET /order/api/orders/tok': order({ paymentMethod: 'CASH', paymentStatus: 'UNPAID', venueOrders: [vo(1, 'KESE', 'NEW')] }),
      'POST /order/api/orders/tok/cancel': order({ status: 'CANCELLED', paymentMethod: 'CASH', paymentStatus: 'UNPAID', venueOrders: [vo(1, 'KESE', 'CANCELLED')] }),
    })
    renderStatus()
    await userEvent.click(await screen.findByRole('button', { name: 'Отменить заказ' }))
    const dialog = screen.getByRole('dialog', { name: 'Отменить заказ?' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Да, отменить' }))
    expect(await screen.findByText('Заказ отменён')).toBeInTheDocument()
    expect(fetch).toHaveBeenCalledWith('/order/api/orders/tok/cancel', expect.objectContaining({ method: 'POST' }))
    expect(screen.queryByRole('link', { name: 'Уведомления в Telegram' })).not.toBeInTheDocument()
  })
})
