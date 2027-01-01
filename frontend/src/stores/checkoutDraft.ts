import { create } from 'zustand'
import { persist } from 'zustand/middleware'

export const emptyAddress = { address: '', entrance: '', floor: '', apartment: '', landmark: '' }
export type DraftAddress = typeof emptyAddress
export type DraftContact = { name: string; phone: string; comment: string }

interface CheckoutDraftState {
  address: DraftAddress
  contact: DraftContact
  payment: 'ONLINE' | 'CASH'
  setAddress: (patch: Partial<DraftAddress>) => void
  setContact: (patch: Partial<DraftContact>) => void
  setPayment: (payment: 'ONLINE' | 'CASH') => void
  clear: () => void
}

const initial = { address: emptyAddress, contact: { name: '', phone: '+996', comment: '' }, payment: 'ONLINE' as const }

/**
 * Черновик оформления доставки в localStorage: гость ушёл в меню добавить блюдо или закрыл вкладку —
 * адрес, контакты и способ оплаты на месте. Согласие не храним: его отмечают к каждому заказу.
 */
export const useCheckoutDraft = create<CheckoutDraftState>()(
  persist(
    (set) => ({
      ...initial,
      setAddress: (patch) => set((s) => ({ address: { ...s.address, ...patch } })),
      setContact: (patch) => set((s) => ({ contact: { ...s.contact, ...patch } })),
      setPayment: (payment) => set({ payment }),
      clear: () => set(initial),
    }),
    { name: 'fc-checkout', partialize: ({ address, contact, payment }) => ({ address, contact, payment }) },
  ),
)
