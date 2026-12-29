import { useRef, type ReactNode } from 'react'
import type { Schemas } from '../../../api/client'

type Place = Pick<Schemas['TableRequest'], 'number' | 'x' | 'y' | 'rotation' | 'width' | 'height' | 'shape'> & { demo?: boolean | null }
interface Props<T extends Place> {
  tables: T[]
  readOnly?: boolean
  zoom?: number
  selected?: number
  color?: (table: T) => string
  label?: (table: T) => ReactNode
  /** Рабочий план «Зала»: высота — только до последнего стола, без сетки редактора и меток DEMO, плитка ≥ 44 px. */
  fit?: boolean
  onSelect?: (index: number) => void
  onMove?: (index: number, x: number, y: number) => void
}

const clamp = (n: number) => Math.max(0, Math.min(1000, Math.round(n * 100) / 100))
export function FloorCanvas<T extends Place>({ tables, readOnly = true, zoom = 1, selected, color, label, onSelect, onMove, fit = false }: Props<T>) {
  const drag = useRef<{ pointer: number; x: number; y: number; left: number; top: number } | null>(null)
  // по вертикали координаты 0–1000 делятся на extent: пустой низ квадрата не отнимает экран планшета
  const extent = fit ? Math.min(1000, Math.max(200, ...tables.map((t) => (t.y ?? 500) + (t.height ?? 80) / 2)) + 80) : 1000
  return (
    <div className="overflow-auto rounded-2xl border bg-white p-8" style={{ maxHeight: '70vh' }}>
      <div className="relative min-w-[500px] bg-stone-50" style={fit ? { width: zoom * 100 + '%', aspectRatio: `1000 / ${extent}` } : {
        width: zoom * 100 + '%', aspectRatio: '1', backgroundImage: 'radial-gradient(#ccc 1px, transparent 1px)', backgroundSize: '5% 5%',
      }}>
        {tables.map((table, i) => {
          const x = table.x ?? 500
          const y = table.y ?? 500
          const style = {
            left: x / 10 + '%', top: (y / extent) * 100 + '%', width: (table.width ?? 100) / 10 + '%',
            height: ((table.height ?? 80) / extent) * 100 + '%', backgroundColor: color?.(table) ?? '#fae6c8',
            transform: `translate(-50%, -50%) rotate(${table.rotation ?? 0}deg)`,
            borderRadius: table.shape === 'ROUND' ? '50%' : '10%',
          }
          const content = <span style={{ transform: `rotate(-${table.rotation ?? 0}deg)` }}>
            {label?.(table) ?? table.number}
            {table.demo && !fit && <small className="block rounded bg-black px-1 text-white">DEMO</small>}
          </span>
          const base = `absolute flex items-center justify-center border text-sm font-semibold text-center ${fit ? 'min-h-11 min-w-max px-1.5 leading-tight' : ''}`
          if (readOnly) return <div key={i} className={base} style={style}>{content}</div>
          return <button key={i} type="button" autoFocus={selected === i} aria-pressed={selected === i} style={style}
            className={base + ` select-none aria-pressed:z-10 aria-pressed:ring-4 aria-pressed:ring-brand ${onMove ? 'touch-none cursor-grab' : ''}`}
            // в редакторе фокус выбирает стол для стрелок; в «Зале» Tab не должен листать панель стола
            onFocus={onMove ? () => onSelect?.(i) : undefined}
            onClick={() => onSelect?.(i)}
            onPointerDown={e => {
              if (!onMove || e.button !== 0 || !e.isPrimary || e.currentTarget.matches(':disabled')) return
              e.currentTarget.focus()
              e.currentTarget.setPointerCapture(e.pointerId)
              drag.current = { pointer: e.pointerId, x, y, left: e.clientX, top: e.clientY }
            }}
            onPointerCancel={() => { drag.current = null }}
            onPointerUp={() => { drag.current = null }}
            onLostPointerCapture={() => { drag.current = null }}
            onPointerMove={e => {
              const d = drag.current
              if (!d || d.pointer !== e.pointerId) return
              const scale = 1000 / e.currentTarget.parentElement!.getBoundingClientRect().width
              onMove?.(i, clamp(d.x + (e.clientX - d.left) * scale), clamp(d.y + (e.clientY - d.top) * scale))
            }}
            onKeyDown={e => {
              if (!onMove) return
              const step = e.shiftKey ? 50 : 10
              const dx = e.key === 'ArrowLeft' ? -step : e.key === 'ArrowRight' ? step : 0
              const dy = e.key === 'ArrowUp' ? -step : e.key === 'ArrowDown' ? step : 0
              if (!dx && !dy) return
              e.preventDefault()
              onMove?.(i, clamp(x + dx), clamp(y + dy))
            }}>{content}</button>
        })}
      </div>
    </div>
  )
}
