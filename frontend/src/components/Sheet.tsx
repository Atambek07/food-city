import { useEffect, useRef, type PointerEvent, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Icon } from './Icon'

const CLOSE_DISTANCE = 120 // px: дальше — закрываем
const CLOSE_VELOCITY = 0.5 // px/мс: быстрый смахивающий жест закрывает даже с короткого хода
const EASE = 'cubic-bezier(0.32, 0.72, 0, 1)'

/**
 * Карточка блюда / комбо: на телефоне — шторка снизу, которую можно смахнуть вниз за шапку (ход 1:1 с пальцем,
 * решение по пройденному пути или скорости), на широком экране — окно по центру. Esc и тап по фону закрывают.
 */
export function Sheet({ titleId, title, onClose, children }: { titleId: string; title: ReactNode; onClose: () => void; children: ReactNode }) {
  const { t } = useTranslation()
  const panel = useRef<HTMLDivElement>(null)
  const drag = useRef<{ startY: number; lastY: number; lastT: number; v: number } | null>(null)
  const close = useRef(onClose)
  close.current = onClose

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && close.current()
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])

  const setY = (y: number, transition = 'none') => {
    if (!panel.current) return
    panel.current.style.transition = transition
    panel.current.style.transform = y ? `translateY(${y}px)` : ''
  }

  function down(e: PointerEvent<HTMLDivElement>) {
    if ((e.target as Element).closest('button') || !window.matchMedia('(max-width: 639px)').matches) return
    e.currentTarget.setPointerCapture(e.pointerId)
    drag.current = { startY: e.clientY, lastY: e.clientY, lastT: e.timeStamp, v: 0 }
  }

  function move(e: PointerEvent<HTMLDivElement>) {
    const d = drag.current
    if (!d) return
    d.v = (e.clientY - d.lastY) / Math.max(1, e.timeStamp - d.lastT)
    d.lastY = e.clientY
    d.lastT = e.timeStamp
    const dy = e.clientY - d.startY
    setY(dy > 0 ? dy : dy / 4) // вверх — с сопротивлением: дальше открываться некуда
  }

  function up() {
    const d = drag.current
    drag.current = null
    if (!d) return
    const dy = d.lastY - d.startY
    if (dy > CLOSE_DISTANCE || d.v > CLOSE_VELOCITY) {
      setY(window.innerHeight, `transform 200ms ${EASE}`)
      window.setTimeout(() => close.current(), 200)
    } else {
      setY(0, `transform 300ms ${EASE}`)
    }
  }

  return (
    <div className="anim-fade fixed inset-0 z-20 flex items-end justify-center bg-black/40 sm:items-center sm:p-4" onClick={onClose}>
      <div
        ref={panel}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        className="anim-sheet max-h-[90dvh] w-full max-w-md overflow-y-auto rounded-t-2xl bg-cream px-4 pb-4 sm:rounded-2xl sm:pt-4"
        onClick={(e) => e.stopPropagation()}
      >
        <div onPointerDown={down} onPointerMove={move} onPointerUp={up} onPointerCancel={up} className="sticky top-0 -mx-4 touch-none bg-cream px-4 pt-2 sm:static sm:pt-0">
          <div aria-hidden="true" className="mx-auto mb-2 h-1 w-10 rounded-full bg-muted/30 sm:hidden" />
          <div className="flex items-start justify-between gap-2 pb-1">
            <h2 id={titleId} className="text-xl font-semibold">{title}</h2>
            <button type="button" onClick={onClose} aria-label={t('dish.close')} className="-mr-2 flex h-11 w-11 shrink-0 items-center justify-center rounded-full text-muted hover:bg-ink/5">
              <Icon name="x" />
            </button>
          </div>
        </div>
        {children}
      </div>
    </div>
  )
}
