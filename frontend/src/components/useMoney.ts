import { useTranslation } from 'react-i18next'
import { fromCents, toCents } from '../features/menu/money'

/** Деньги API (`"350.00"`) → «350 сом»; от 10 000 — с узким неразрывным пробелом «12 500 сом» (четырёхзначные по норме слитно). */
export function useMoney() {
  const { t } = useTranslation()
  return (money: string) => t('money', { value: groupThousands(fromCents(toCents(money))) })
}

export function groupThousands(value: string): string {
  const [whole, frac] = value.split('.')
  if (whole.replace('-', '').length < 5) return value
  return whole.replace(/\B(?=(\d{3})+(?!\d))/g, '\u202F') + (frac ? '.' + frac : '')
}
