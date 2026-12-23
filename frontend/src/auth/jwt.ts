/** Claims access-токена (AT-02): `sub`, `role`, `venueId` (повар, менеджер), `hallId` (официант), `exp` в секундах. */
export interface Claims {
  sub: string
  role: string
  venueId?: number
  hallId?: number
  exp: number
}

/** Читает claims без проверки подписи: подпись проверяет сервер, клиенту нужны только роль, точка, зал и срок. */
export function decodeJwt(token: string | null): Claims | null {
  const payload = token?.split('.')[1]
  if (!payload) return null
  try {
    const json = atob(payload.replace(/-/g, '+').replace(/_/g, '/'))
    const claims = JSON.parse(json) as Claims
    return typeof claims.role === 'string' && typeof claims.exp === 'number' ? claims : null
  } catch {
    return null
  }
}

/** Токен истекает в ближайшие `marginSec` секунд (или уже истёк). */
export function expiresSoon(claims: Claims, marginSec = 60): boolean {
  return claims.exp * 1000 - Date.now() < marginSec * 1000
}
