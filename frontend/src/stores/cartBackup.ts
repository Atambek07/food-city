import type { CartLine } from './cart'

const KEY = 'fc-cart-backup'

/**
 * Копия корзины онлайн-заказа: корзину чистим сразу после создания заказа (повторный заказ не уйдёт),
 * а при отказе банка или таймауте оплаты гость возвращает её кнопкой на `/pay` (дизайн V2-Pay ⑤).
 */
export function saveCartBackup(token: string, lines: CartLine[]): void {
  try {
    localStorage.setItem(KEY, JSON.stringify({ token, lines }))
  } catch {
    // нет хранилища (приватный режим) — вернуть корзину будет нельзя, заказ это не ломает
  }
}

export function readCartBackup(token: string): CartLine[] | null {
  try {
    const saved = JSON.parse(localStorage.getItem(KEY) ?? 'null') as { token: string; lines: CartLine[] } | null
    return saved?.token === token && Array.isArray(saved.lines) ? saved.lines : null
  } catch {
    return null
  }
}

export function dropCartBackup(): void {
  try {
    localStorage.removeItem(KEY)
  } catch {
    // нечего удалять
  }
}
