import { useTranslation } from 'react-i18next'
import { setLang, type Lang } from '../i18n'

const LANGS: { code: Lang; label: string }[] = [
  { code: 'kg', label: 'KG' },
  { code: 'ru', label: 'RU' },
]

export function LangSwitch() {
  const { i18n } = useTranslation()
  return (
    <div role="group" aria-label="Язык / Тил" className="flex gap-1">
      {LANGS.map(({ code, label }) => (
        <button
          key={code}
          type="button"
          aria-pressed={i18n.language === code}
          onClick={() => setLang(code)}
          className={`rounded px-2 py-1 text-sm ${i18n.language === code ? 'bg-cream text-brand' : 'text-cream/80'}`}
        >
          {label}
        </button>
      ))}
    </div>
  )
}
