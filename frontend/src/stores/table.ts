import { create } from 'zustand'
import { persist } from 'zustand/middleware'

export interface GuestTable {
  qrToken: string
  number: string
  hallName: { kg: string; ru: string }
}

interface TableState {
  table: GuestTable | null
  savedAt: number
  setTable: (table: GuestTable) => void
  clearTable: () => void
}

/** Визит длится до 4 ч (дизайн V2-QR): потом стол забываем, чтобы вчерашний QR не оформил заказ на чужой стол. */
export const TABLE_TTL_MS = 4 * 60 * 60 * 1000

/** Стол из QR (`/t/{qrToken}`, ТЗ С1): плашка на экранах гостя и `tableQrToken` в заказе «За столом». */
export const useTable = create<TableState>()(
  persist(
    (set) => ({
      table: null,
      savedAt: 0,
      setTable: (table) => set({ table, savedAt: Date.now() }),
      clearTable: () => set({ table: null, savedAt: 0 }),
    }),
    { name: 'fc-table' },
  ),
)

export function useCurrentTable(): GuestTable | null {
  const { table, savedAt } = useTable()
  return table && Date.now() - savedAt < TABLE_TTL_MS ? table : null
}
