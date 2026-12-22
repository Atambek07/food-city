/**
 * Деньги приходят строкой `"350.00"` (OpenAPI Money). Для подсказки суммы на клиенте считаем в тыйынах (целые),
 * итог всё равно пересчитывает сервер (ТЗ §15).
 */
export function toCents(money: string): number {
  const [whole, frac = ''] = money.split('.')
  const sign = whole.startsWith('-') ? -1 : 1
  return sign * (Math.abs(Number(whole)) * 100 + Number(frac.padEnd(2, '0').slice(0, 2)))
}

export function fromCents(cents: number): string {
  const sign = cents < 0 ? '-' : ''
  const abs = Math.abs(cents)
  const frac = abs % 100
  return `${sign}${Math.floor(abs / 100)}${frac ? '.' + String(frac).padStart(2, '0') : ''}`
}
