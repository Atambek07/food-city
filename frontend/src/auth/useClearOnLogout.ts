import { useEffect } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useAuth } from '../stores/auth'
import { useCart, useStaffCart } from '../stores/cart'
import { useCheckoutDraft } from '../stores/checkoutDraft'
import { useMyOrders } from '../stores/myOrders'

/**
 * Любой выход (кнопка, отказ refresh, выход в другой вкладке) стирает данные прошлого сотрудника:
 * кэш запросов, корзину, черновик оформления (адрес, телефон) и ссылки «Мои заказы» — следующий на этом устройстве их не увидит.
 */
export function useClearOnLogout(): void {
  const queryClient = useQueryClient()
  useEffect(
    () =>
      useAuth.subscribe((state, prev) => {
        if (prev.accessToken && !state.accessToken) {
          queryClient.clear()
          useCart.getState().clear()
          useStaffCart.getState().clear()
          useMyOrders.getState().clear()
          useCheckoutDraft.getState().clear()
        }
      }),
    [queryClient],
  )
}
