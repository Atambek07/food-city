import { useTranslation } from 'react-i18next'

export type Stage = { key: string; title: string; sub?: string; state: 'done' | 'now' | 'next' }

/** Этапы «готово → сейчас → дальше» словами и кружками: бронь и доставка отвечают гостю «что сейчас и что потом». */
export function Stages({ label, stages }: { label: string; stages: Stage[] }) {
  const { t } = useTranslation()
  return (
    <section aria-label={label} className="grid gap-3 rounded-2xl bg-white p-4">
      <ol className="grid gap-3">
        {stages.map((s) => (
          <li key={s.key} className="flex items-start gap-3">
            <span aria-hidden="true" className={`flex h-[22px] w-[22px] shrink-0 items-center justify-center rounded-full text-sm font-semibold text-white ${
              s.state === 'done' ? 'bg-st-ready-ink' : s.state === 'now' ? 'border-[3px] border-brand bg-white' : 'border-2 border-st-new bg-white'}`}>
              {s.state === 'done' ? '✓' : ''}
            </span>
            <span className="flex flex-col">
              <span className={`font-semibold ${s.state === 'now' ? 'text-brand' : s.state === 'next' ? 'text-muted' : ''}`}>
                {s.title}<span className="sr-only"> — {t(`booking.stage.${s.state}`)}</span>
              </span>
              {s.sub && <span className="text-sm text-muted">{s.sub}</span>}
            </span>
          </li>
        ))}
      </ol>
    </section>
  )
}
