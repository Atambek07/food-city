import { useTranslation } from 'react-i18next'
import { fromCents, toCents } from '../features/menu/money'

/** Деньги API (`"350.00"`) → «350 сом». */
export function useMoney() {
  const { t } = useTranslation()
  return (money: string) => t('money', { value: fromCents(toCents(money)) })
}
