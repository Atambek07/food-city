import { useEffect, useRef, useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { problemText } from '../api/problem'

const FOCUSABLE = 'button:not([disabled]), input:not([disabled]), textarea:not([disabled]), select:not([disabled]), a[href], [tabindex]:not([tabindex="-1"])'

/**
 * Модальное окно: затемнение, Esc закрывает, фокус переходит внутрь один раз при открытии, Tab не выходит
 * за окно, после закрытия фокус возвращается на кнопку, которая его открыла. `error` — ошибка действия внутри окна (Error или готовый текст).
 * `side` — лист слева на всю высоту (бургер-меню гостя, AT-12b).
 */
export function Dialog({ title, onClose, error, children, className = '', side = false }: { title: string; onClose: () => void; error?: Error | string | null; children: ReactNode; className?: string; side?: boolean }) {
  const { t } = useTranslation()
  const ref = useRef<HTMLDivElement>(null)
  const close = useRef(onClose)
  close.current = onClose

  useEffect(() => {
    const trigger = document.activeElement as HTMLElement | null
    ref.current?.querySelector<HTMLElement>(FOCUSABLE)?.focus()
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') close.current()
      if (e.key !== 'Tab' || !ref.current) return
      const items = [...ref.current.querySelectorAll<HTMLElement>(FOCUSABLE)]
      if (items.length === 0) return
      const first = items[0]
      const last = items[items.length - 1]
      if (e.shiftKey && (document.activeElement === first || !ref.current.contains(document.activeElement))) {
        e.preventDefault()
        last.focus()
      } else if (!e.shiftKey && (document.activeElement === last || !ref.current.contains(document.activeElement))) {
        e.preventDefault()
        first.focus()
      }
    }
    window.addEventListener('keydown', onKey)
    return () => {
      window.removeEventListener('keydown', onKey)
      trigger?.focus?.()
    }
  }, [])

  return (
    <div className={`fixed inset-0 z-30 flex bg-black/50 ${side ? 'justify-start' : 'items-center justify-center p-4'}`} onClick={() => close.current()}>
      <div
        ref={ref}
        role="dialog"
        aria-modal="true"
        aria-label={title}
        onClick={(e) => e.stopPropagation()}
        className={`max-h-full w-full overflow-y-auto bg-white p-6 text-ink ${side ? 'h-full max-w-xs rounded-r-2xl' : 'max-w-md rounded-2xl'} ${className}`}
      >
        <h2 className="mb-4 text-xl font-semibold">{title}</h2>
        {children}
        {error && <p role="alert" className="mt-3 rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{typeof error === 'string' ? error : problemText(error, t)}</p>}
      </div>
    </div>
  )
}

/** Отмена / возврат с причиной (ТЗ §10). `required` — причина обязательна. */
export function ReasonDialog({ title, required, busy, error, onSubmit, onClose }: { title: string; required: boolean; busy: boolean; error?: Error | null; onSubmit: (reason: string) => void; onClose: () => void }) {
  return (
    <Dialog title={title} onClose={onClose} error={error}>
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
        {required ? t('staff.reason') : t('staff.reasonOptional')}
        <textarea value={reason} onChange={(e) => setReason(e.target.value)} required={required} maxLength={500} rows={3} className="field mt-1" />
      </label>
      <div className="mt-4 flex gap-2">
        <button type="button" onClick={onClose} className="btn btn-secondary flex-1">{t('staff.back')}</button>
        <button type="submit" disabled={busy || (required && !reason.trim())} className="btn btn-danger flex-1">{t('staff.confirm')}</button>
      </div>
    </form>
  )
}
