import { useTranslation } from 'react-i18next'

/**
 * Политика конфиденциальности `/privacy` (решение 2026-12-22 «Согласие на данные»). Юридический текст не выдумываем:
 * ⚠ страница-заглушка, пока юрист заведения не согласует текст KG/RU и срок хранения.
 */
export function PrivacyPage() {
  const { t } = useTranslation()
  return (
    <main className="grid gap-4 p-4 pb-10">
      <h1 className="text-2xl font-semibold">{t('privacy.title')}</h1>
      <p role="note" className="rounded-2xl border-2 border-st-cooking-ink bg-st-cooking p-4 font-semibold text-st-cooking-ink">{t('privacy.draft')}</p>
      <section className="grid gap-2 rounded-2xl bg-white p-4">
        <h2 className="font-semibold">{t('privacy.whatTitle')}</h2>
        <p>{t('privacy.what')}</p>
        <h2 className="mt-2 font-semibold">{t('privacy.whyTitle')}</h2>
        <p>{t('privacy.why')}</p>
        <h2 className="mt-2 font-semibold">{t('privacy.publicTitle')}</h2>
        <p>{t('privacy.public')}</p>
      </section>
    </main>
  )
}
