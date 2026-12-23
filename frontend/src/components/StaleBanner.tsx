import { useTranslation } from 'react-i18next'

/** WebSocket сдался после нескольких обрывов (дизайн V2-Offline): честно говорим и даём проверить вручную. */
export function StaleBanner({ onCheck }: { onCheck: () => void }) {
  const { t } = useTranslation()
  return (
    <div role="status" className="flex w-full items-center justify-between gap-2 rounded-2xl bg-st-cooking px-4 py-2 text-left text-sm font-semibold text-st-cooking-ink">
      <span>{t('live.stale')}</span>
      <button type="button" onClick={onCheck} className="btn shrink-0 bg-white text-st-cooking-ink">{t('live.check')}</button>
    </div>
  )
}
