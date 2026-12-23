import { create } from 'zustand'
import { persist } from 'zustand/middleware'

interface AuthState {
  accessToken: string | null
  refreshToken: string | null
  setTokens: (accessToken: string, refreshToken: string) => void
  logout: () => void
}

/** Токены входа. Обновление access по refresh — `ensureFreshToken` в api/client (AT-13a). */
export const useAuth = create<AuthState>()(
  persist(
    (set) => ({
      accessToken: null,
      refreshToken: null,
      setTokens: (accessToken, refreshToken) => set({ accessToken, refreshToken }),
      logout: () => set({ accessToken: null, refreshToken: null }),
    }),
    { name: 'fc-auth' },
  ),
)

// Вторая вкладка вошла, вышла или обновила токены — подхватываем, чтобы не отправить старый refresh
if (typeof window !== 'undefined') {
  window.addEventListener('storage', (e) => {
    if (e.key === 'fc-auth') void useAuth.persist.rehydrate()
  })
}
