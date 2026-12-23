const KEY = 'fc-checkout-attempt'

/** FNV-1a 32 бита: тело заказа с телефоном в хранилище не кладём, только отпечаток. */
export function hashBody(body: string): string {
  let h = 0x811c9dc5
  for (let i = 0; i < body.length; i++) h = Math.imul(h ^ body.charCodeAt(i), 0x01000193)
  return (h >>> 0).toString(16)
}

/**
 * Idempotency-Key попытки оформления (ТЗ §6.3) в sessionStorage до успешного ответа: двойной клик, обрыв сети,
 * перезагрузка страницы с тем же телом — тот же ключ (сервер вернёт уже созданный заказ); тело изменилось — новый ключ (иначе 409).
 */
export function attemptKey(body: string): string {
  const bodyHash = hashBody(body)
  try {
    const saved = JSON.parse(sessionStorage.getItem(KEY) ?? 'null') as { key: string; bodyHash: string } | null
    if (saved?.bodyHash === bodyHash) return saved.key
  } catch {
    // испорченная запись — начнём новую попытку
  }
  const key = crypto.randomUUID()
  try {
    sessionStorage.setItem(KEY, JSON.stringify({ key, bodyHash }))
  } catch {
    // без хранилища ключ живёт только в этом вызове
  }
  return key
}

export function finishAttempt(): void {
  try {
    sessionStorage.removeItem(KEY)
  } catch {
    // нечего удалять
  }
}
