import { useTranslation } from 'react-i18next'
import { useLocalized } from '../../components/useLocalized'
import { useCurrentTable, useTable } from '../../stores/table'

/** «Стол 1-07 · 1 этаж» на экранах гостя после входа по QR; × — гость ушёл от стола (заказ с собой). */
export function TableBadge() {
  const { t } = useTranslation()
  const l = useLocalized()
  const table = useCurrentTable()
  const clearTable = useTable((s) => s.clearTable)
  if (!table) return null
  return (
    <div className="flex items-center gap-1 px-4 pt-3">
      <span className="rounded-full bg-brand px-3 py-1.5 text-sm font-semibold text-white">
        {t('table.badge', { number: table.number, hall: l(table.hallName) })}
      </span>
      <button type="button" onClick={clearTable} aria-label={t('table.forget')} className="flex h-11 w-11 items-center justify-center rounded-full text-xl text-muted">×</button>
    </div>
  )
}
