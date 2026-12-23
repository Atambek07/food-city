import { useEffect, useRef, useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'

/** Модальное окно: затемнение, Esc закрывает, фокус переходит внутрь. */
export function Dialog({ title, onClose, children, className = '' }: { title: string; onClose: () => void; children: ReactNode; className?: string }) {
  const ref = useRef<HTMLDivElement>(null)
  useEffect(() => {
    ref.current?.querySelector<HTMLElement>('input, textarea, select, button')?.focus()
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose()
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])
  return (
    <div className="fixed inset-0 z-30 flex items-center justify-center bg-black/50 p-4" onClick={onClose}>
      <div
        ref={ref}
        role="dialog"
        aria-modal="true"
        aria-label={title}
        onClick={(e) => e.stopPropagation()}
        className={`max-h-full w-full max-w-md overflow-y-auto rounded-3xl bg-white p-6 text-ink ${className}`}
      >
        <h2 className="mb-4 text-xl font-bold">{title}</h2>
        {children}
      </div>
    </div>
  )
}

/** Отмена / возврат с причиной (ТЗ §10). `required` — причина обязательна. */
export function ReasonDialog({ title, required, busy, onSubmit, onClose }: { title: string; required: boolean; busy: boolean; onSubmit: (reason: string) => void; onClose: () => void }) {
  return (
    <Dialog title={title} onClose={onClose}>
      <ReasonForm required={required} busy={busy} onSubmit={onSubmit} onClose={onClose} />
    </Dialog>
  )
}

function ReasonForm({ required, busy, onSubmit, onClose }: { required: boolean; busy: boolean; onSubmit: (reason: string) => void; onClose: () => void }) {
  const { t } = useTranslation()
  const [reason, setReason] = useState('')
  return (
    <form
      onSubmit={(e) => {
        e.preventDefault()
        onSubmit(reason.trim())
      }}
    >
      <label className="block font-medium">
        {t('staff.reason')}
        <textarea value={reason} onChange={(e) => setReason(e.target.value)} required={required} maxLength={500} rows={3} className="field mt-1" />
      </label>
      <div className="mt-4 flex gap-2">
        <button type="button" onClick={onClose} className="btn btn-secondary flex-1">{t('staff.back')}</button>
        <button type="submit" disabled={busy || (required && !reason.trim())} className="btn btn-danger flex-1">{t('staff.confirm')}</button>
      </div>
    </form>
  )
}
