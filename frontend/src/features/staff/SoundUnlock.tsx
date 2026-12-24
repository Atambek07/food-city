import { useTranslation } from 'react-i18next'

/** Баннер «Нажмите, чтобы включить звук» после перезагрузки (браузер не играет звук без жеста). */
export function SoundUnlock({ locked, onUnlock }: { locked: boolean; onUnlock: () => void }) {
  const { t } = useTranslation()
  if (!locked) return null
  return (
    <button type="button" onClick={onUnlock} className="btn w-full rounded-none bg-st-cooking text-st-cooking-ink min-h-13">
      🔔 {t('staff.soundUnlock')}
    </button>
  )
}
