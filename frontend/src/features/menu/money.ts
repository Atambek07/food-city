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

/**
 * Доля «поровну на people» — вверх до тыйына: 1000 / 3 = 333.34, а не 333.33. Иначе после всех долей стол должен 0.01
 * и не закрывается; переплату последней доли сервер не возьмёт — он принимает не больше остатка.
 */
export function splitEqually(due: string, people: number): string {
  return (Math.ceil(toCents(due) / people) / 100).toFixed(2)
}

/** Поле суммы: на телефоне с русской раскладкой десятичный разделитель — запятая, сервер ждёт точку. */
export function decimalInput(value: string): string {
  return value.replace(',', '.')
}
