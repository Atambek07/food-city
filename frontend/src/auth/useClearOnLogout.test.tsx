import { describe, expect, it } from 'vitest'
import { renderHook } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { useAuth } from '../stores/auth'
import { useCart, useStaffCart } from '../stores/cart'
import { useCheckoutDraft } from '../stores/checkoutDraft'
import { useMyOrders } from '../stores/myOrders'
import { useClearOnLogout } from './useClearOnLogout'

describe('useClearOnLogout', () => {
  it('выход стирает кэш запросов, обе корзины, черновик оформления и «Мои заказы» устройства', () => {
    const client = new QueryClient()
    client.setQueryData(['cashier', ''], [{ id: 1 }])
    const line = { venueSlug: 'kese', dishId: 1, name: { kg: 'a', ru: 'a' }, optionIds: [], optionNames: [], unitCents: 100 }
    useCart.getState().add(line)
    useStaffCart.getState().add(line)
    useMyOrders.getState().add({ token: 't', number: 'F-1', createdAt: '2026-12-24T12:00:00+06:00' })
    useCheckoutDraft.getState().setAddress({ address: 'Токтогула 112' })
    useAuth.getState().setTokens('a.b.c', 'r')
    renderHook(() => useClearOnLogout(), { wrapper: ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider> })
    useAuth.getState().logout()
    expect(client.getQueryData(['cashier', ''])).toBeUndefined()
    expect(useCart.getState().lines).toHaveLength(0)
    expect(useStaffCart.getState().lines).toHaveLength(0)
    expect(useMyOrders.getState().orders).toHaveLength(0)
    expect(useCheckoutDraft.getState().address.address).toBe('')
  })
})
