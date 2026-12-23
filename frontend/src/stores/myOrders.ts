import { create } from 'zustand'
import { persist } from 'zustand/middleware'

export interface MyOrder {
  token: string
  number: string
  createdAt: string
}

interface MyOrdersState {
  orders: MyOrder[]
  add: (order: MyOrder) => void
  clear: () => void
}

/** Заказы с этого устройства (дизайн V2-Burger «для гостя без входа — из localStorage»): ссылки на `/o/{token}`, последние 20. */
export const useMyOrders = create<MyOrdersState>()(
  persist(
    (set) => ({
      orders: [],
      add: (order) => set((s) => ({ orders: [order, ...s.orders.filter((o) => o.token !== order.token)].slice(0, 20) })),
      clear: () => set({ orders: [] }),
    }),
    { name: 'fc-my-orders' },
  ),
)
