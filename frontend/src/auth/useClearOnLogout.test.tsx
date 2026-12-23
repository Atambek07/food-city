import { describe, expect, it } from 'vitest'
import { renderHook } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { useAuth } from '../stores/auth'
import { useCart, useStaffCart } from '../stores/cart'
import { useClearOnLogout } from './useClearOnLogout'

describe('useClearOnLogout', () => {
  it('выход стирает кэш запросов и обе корзины', () => {
    const client = new QueryClient()
    client.setQueryData(['cashier', ''], [{ id: 1 }])
    const line = { venueSlug: 'kese', dishId: 1, name: { kg: 'a', ru: 'a' }, optionIds: [], optionNames: [], unitCents: 100 }
    useCart.getState().add(line)
    useStaffCart.getState().add(line)
    useAuth.getState().setTokens('a.b.c', 'r')
    renderHook(() => useClearOnLogout(), { wrapper: ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider> })
    useAuth.getState().logout()
    expect(client.getQueryData(['cashier', ''])).toBeUndefined()
    expect(useCart.getState().lines).toHaveLength(0)
    expect(useStaffCart.getState().lines).toHaveLength(0)
  })
})
