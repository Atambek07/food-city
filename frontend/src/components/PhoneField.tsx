import { useId } from 'react'
import { useTranslation } from 'react-i18next'

/** 9 цифр после +996 → «555 12 34 56». */
function format(digits: string): string {
  return [digits.slice(0, 3), digits.slice(3, 5), digits.slice(5, 7), digits.slice(7, 9)].filter(Boolean).join(' ')
}

/**
 * Телефон Кыргызстана с маской: «+996» зафиксировано, гость вводит 9 цифр (ТЗ §6.3, OpenAPI `Phone`).
 * `value` и `onChange` — полный номер `+996XXXXXXXXX` (неполный — как есть, форма не отправится: `pattern`).
 */
export function PhoneField({ value, onChange, label }: { value: string; onChange: (phone: string) => void; label?: string }) {
  const { t } = useTranslation()
  const digits = value.replace(/^\+996/, '').replace(/\D/g, '')
  const id = useId()
  return (
    <div>
      <label htmlFor={id} className="block font-medium">{label ?? t('form.phone')}</label>
      <span className="field mt-1 flex items-center gap-2 focus-within:outline-2 focus-within:outline-offset-2 focus-within:outline-brand">
        <span id={`${id}-code`} className="font-semibold text-muted">+996</span>
        <input
          id={id}
          aria-describedby={`${id}-code`}
          type="tel"
          inputMode="numeric"
          autoComplete="tel-national"
          value={format(digits)}
          onChange={(e) => onChange(`+996${e.target.value.replace(/\D/g, '').slice(0, 9)}`)}
          required
          pattern="\d{3} \d{2} \d{2} \d{2}"
          title={t('form.phoneHint')}
          placeholder="555 12 34 56"
          className="min-w-0 flex-1 bg-transparent outline-none"
        />
      </span>
    </div>
  )
}

export const isFullPhone = (phone: string) => /^\+996\d{9}$/.test(phone)
