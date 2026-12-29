import { useState } from 'react'
import { Link } from 'react-router'
import { useTranslation } from 'react-i18next'
import { useLocalized } from '../../components/useLocalized'
import { useCurrentTable, useTable } from '../../stores/table'

/**
 * «Стол 1-07 · 1 этаж» на экранах гостя после входа по QR: ведёт обратно к столу (позвать официанта, счёт).
 * × — гость ушёл от стола; переспрашиваем, чтобы случайное касание не отвязало телефон от стола.
 */
export function TableBadge() {
  const { t } = useTranslation()
  const l = useLocalized()
  const table = useCurrentTable()
  const clearTable = useTable((s) => s.clearTable)
  const [confirming, setConfirming] = useState(false)
  if (!table) return null
  return (
    <div className="flex items-center gap-1 px-4 pt-3">
      <Link to={`/t/${encodeURIComponent(table.qrToken)}`} className="press flex min-h-11 items-center rounded-full bg-brand px-4 text-sm font-semibold text-white">
        {t('table.badge', { number: table.number, hall: l(table.hallName) })}
      </Link>
      {confirming ? (
        <>
          <button type="button" onClick={clearTable} className="btn min-h-11 px-3 text-sm text-st-cancel-ink">{t('table.forgetYes')}</button>
          <button type="button" onClick={() => setConfirming(false)} className="btn min-h-11 px-3 text-sm text-muted">{t('guestVisit.cancel')}</button>
        </>
      ) : (
        <button type="button" onClick={() => setConfirming(true)} aria-label={t('table.forget')} className="ml-1 flex h-11 w-11 items-center justify-center rounded-full text-xl text-muted">×</button>
      )}
    </div>
  )
}
