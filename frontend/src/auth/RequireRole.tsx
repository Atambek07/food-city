import type { ReactNode } from 'react'
import { Navigate, useLocation } from 'react-router'
import { useTranslation } from 'react-i18next'
import { useAuth } from '../stores/auth'
import { decodeJwt, expiresSoon, type Claims } from './jwt'

/** Claims текущего входа (внутри RequireRole всегда есть). */
export function useClaims(): Claims {
  return decodeJwt(useAuth((s) => s.accessToken)) ?? { sub: '', role: '', exp: 0 }
}

/**
 * Экран только для ролей `roles` (ТЗ §7). Нет входа (или access истёк и нечем обновить) → вход персонала,
 * чужая роль → «Нет доступа». Права всё равно проверяет сервер — здесь только навигация.
 */
export function RequireRole({ roles, children }: { roles: string[]; children: ReactNode }) {
  const { t } = useTranslation()
  const location = useLocation()
  const claims = decodeJwt(useAuth((s) => s.accessToken))
  const canRefresh = useAuth((s) => !!s.refreshToken)
  const logout = useAuth((s) => s.logout)

  if (!claims || (expiresSoon(claims, 0) && !canRefresh)) {
    return <Navigate to={`/staff/login?next=${encodeURIComponent(location.pathname)}`} replace />
  }
  if (!roles.includes(claims.role)) {
    return (
      <main className="mx-auto max-w-md p-6 text-center" role="alert">
        <h1 className="text-2xl font-semibold">{t('staff.noAccess')}</h1>
        <p className="mt-2 text-muted">{t('staff.noAccessHint')}</p>
        <button type="button" onClick={logout} className="btn btn-primary mt-4">{t('staff.switchUser')}</button>
      </main>
    )
  }
  return children
}
