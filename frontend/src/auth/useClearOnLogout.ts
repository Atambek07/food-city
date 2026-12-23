import { useEffect } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useAuth } from '../stores/auth'
import { useCart, useStaffCart } from '../stores/cart'

/**
 * Любой выход (кнопка, отказ refresh, выход в другой вкладке) стирает данные прошлого сотрудника:
 * кэш запросов и корзину — следующий на этом устройстве их не увидит.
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
        }
      }),
    [queryClient],
  )
}
