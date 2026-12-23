import { describe, expect, it } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { render } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter, Route, Routes } from 'react-router'
import { mockFetch, renderWithProviders } from '../../test/staff'
import { BankPage } from './BankPage'

const bank = (status: string) => ({ id: 'kY3vQ8nR2mT6wB1xC4zD7e', amount: '1372.00', merchantName: 'Food City', status, createdAt: '2026-12-24T12:00:00+06:00' })
const routes = (
  <Routes>
    <Route path="/bank/pay/:id" element={<BankPage />} />
    <Route path="/pay/:paymentId" element={<p>страница оплаты</p>} />
  </Routes>
)

describe('BankPage', () => {
  it('плашка учебного банка, «Оплатить» подтверждает платёж', async () => {
    const fetch = mockFetch({ 'GET /order/bank/api/payments/kY3vQ8nR2mT6wB1xC4zD7e': bank('PENDING'), 'POST /order/bank/api/payments/kY3vQ8nR2mT6wB1xC4zD7e/confirm': bank('PAID') })
    renderWithProviders(routes, '/bank/pay/kY3vQ8nR2mT6wB1xC4zD7e')
    expect(screen.getByRole('note')).toHaveTextContent('Учебный банк — деньги не списываются')
    expect(await screen.findByText('1372 сом')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Оплатить' }))
    expect(await screen.findByText('Оплачено')).toBeInTheDocument()
    expect(fetch).toHaveBeenCalledWith('/order/bank/api/payments/kY3vQ8nR2mT6wB1xC4zD7e/confirm', expect.objectContaining({ method: 'POST' }))
  })

  it('пришли со страницы оплаты — после «Отклонить» возвращаемся туда', async () => {
    mockFetch({ 'GET /order/bank/api/payments/kY3vQ8nR2mT6wB1xC4zD7e': bank('PENDING'), 'POST /order/bank/api/payments/kY3vQ8nR2mT6wB1xC4zD7e/decline': bank('FAILED') })
    render(
      <QueryClientProvider client={new QueryClient()}>
        <MemoryRouter initialEntries={[{ pathname: '/bank/pay/kY3vQ8nR2mT6wB1xC4zD7e', state: { back: '/pay/9001?token=tok' } }]}>{routes}</MemoryRouter>
      </QueryClientProvider>,
    )
    await userEvent.click(await screen.findByRole('button', { name: 'Отклонить' }))
    expect(await screen.findByText('страница оплаты')).toBeInTheDocument()
  })
})
