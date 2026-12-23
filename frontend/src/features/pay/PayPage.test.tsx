import { beforeEach, describe, expect, it, vi } from 'vitest'
import { act, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { mockFetch, renderWithProviders } from '../../test/staff'
import { useCart } from '../../stores/cart'
import { PayPage } from './PayPage'

const ws = vi.hoisted(() => ({ calls: [] as { topic: string | null; onMessage: (p: unknown) => void; options: Record<string, unknown> }[] }))
vi.mock('../../ws/useStomp', () => ({
  useStomp: (topic: string | null, onMessage: (p: unknown) => void, options: Record<string, unknown>) => void ws.calls.push({ topic, onMessage, options }),
}))

const payment = (status: string, id = 9001) => ({ id, provider: 'TRAINING_BANK', amount: '1305.00', status, bankPaymentId: 'kY3vQ8nR2mT6wB1xC4zD7e', createdAt: '2026-12-24T12:00:00+06:00' })
const order = { id: 1, number: 'F-0142', publicToken: 'tok', type: 'PICKUP', status: 'AWAITING_PAYMENT', paymentMethod: 'ONLINE', paymentStatus: 'PENDING', paymentId: 9001, phone: '+996 *** ** 56', serveToTable: true, subtotal: '1305.00', discount: '0.00', pointsUsed: '0.00', deliveryFee: '0.00', total: '1305.00', lang: 'ru', createdAt: '2026-12-24T12:00:00+06:00', venueOrders: [] }

function renderPay(path = '/pay/9001?token=tok') {
  return renderWithProviders(
    <Routes>
      <Route path="/pay/:paymentId" element={<PayPage />} />
      <Route path="/o/:token" element={<p>статус заказа</p>} />
    </Routes>,
    path,
  )
}

describe('PayPage', () => {
  beforeEach(() => {
    ws.calls = []
    useCart.getState().clear()
    useCart.getState().add({ venueSlug: 'kese', dishId: 1, name: { kg: 'a', ru: 'a' }, optionIds: [], optionNames: [], unitCents: 100 })
  })

  it('ждёт оплату: сумма, QR и «Открыть в банке»; PAID по WS — на статус, корзина очищена', async () => {
    mockFetch({ 'GET /order/api/payments/9001?token=tok': payment('PENDING'), 'GET /order/api/orders/tok': order })
    renderPay()
    expect(await screen.findByRole('heading', { name: '1305 сом' })).toBeInTheDocument()
    expect(await screen.findByText('Заказ F-0142')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Открыть в банке' })).toHaveAttribute('href', '/bank/pay/kY3vQ8nR2mT6wB1xC4zD7e')
    expect(await screen.findByRole('img', { name: /QR/ })).toBeInTheDocument()
    const sub = ws.calls.at(-1)!
    expect(sub.topic).toBe('/topic/payments/9001')
    expect(sub.options).toMatchObject({ auth: false, headers: { token: 'tok' } })

    act(() => sub.onMessage(payment('PAID')))
    expect(await screen.findByText('статус заказа')).toBeInTheDocument()
    expect(useCart.getState().lines).toHaveLength(0)
  })

  it('отказ банка — «Попробовать снова» создаёт новый платёж; корзина цела', async () => {
    const fetch = mockFetch({ 'GET /order/api/payments/9001?token=tok': payment('FAILED'), 'GET /order/api/orders/tok': order, 'POST /order/api/orders/tok/payment': payment('PENDING', 9002), 'GET /order/api/payments/9002?token=tok': payment('PENDING', 9002) })
    renderPay()
    expect(await screen.findByText('Платёж отклонён')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Попробовать снова' }))
    expect(fetch).toHaveBeenCalledWith('/order/api/orders/tok/payment', expect.objectContaining({ method: 'POST' }))
    expect(await screen.findByText('Ждём оплату')).toBeInTheDocument()
    expect(useCart.getState().lines).toHaveLength(1)
  })
})
