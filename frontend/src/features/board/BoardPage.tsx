import { useEffect, useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import i18n from '../../i18n'
import { api, type OrderSchemas } from '../../api/client'
import { useStomp } from '../../ws/useStomp'

type Board = OrderSchemas['Board']
type Item = OrderSchemas['BoardItem']
const keyOf = (x: Item) => `${x.orderNumber}:${x.venueId}`
const HIGHLIGHT_MS = 10_000 // новый готовый номер подсвечен 10 с (дизайн S06)
const kg = i18n.getFixedT('kg')
const ru = i18n.getFixedT('ru')

/**
 * Табло /board (ТЗ С10, дизайн V2-Board): ТВ 1080p, читается с 5 м, без входа. Подписи KG сверху, RU ниже.
 * GET /api/board + /topic/board (тело события не фиксировано в order.yaml — по событию просто перечитываем табло).
 */
export function BoardPage() {
  const queryClient = useQueryClient()
  // shortcut: опрос раз в минуту страхует от потерянного WS на ТВ без присмотра; убрать, если мешает нагрузке
  const board = useQuery({ queryKey: ['board'], queryFn: () => api<Board>('order', '/api/board', { auth: false }), refetchInterval: 60_000 })
  const resync = () => void queryClient.invalidateQueries({ queryKey: ['board'] })
  useStomp('/topic/board', resync, { onConnect: resync, auth: false })
  const fresh = useFreshReady(board.data?.ready)
  const clock = useClock()

  return (
    <div className="grid h-dvh grid-rows-[auto_1fr] overflow-hidden bg-cream text-ink">
      <header className="flex items-center justify-between bg-brand px-10 py-4 text-cream">
        <h1 className="text-5xl font-extrabold tracking-wide">FOOD CITY</h1>
        <p className="text-5xl font-bold tabular-nums" aria-label="time">{clock}</p>
      </header>
      {board.error ? (
        <p role="alert" className="p-10 text-4xl">{ru('app.error')}</p>
      ) : (
        <main className="grid grid-cols-2">
          <Column id="preparing" items={board.data?.preparing ?? []} numberClass="text-6xl" className="p-10" fresh={new Set()} />
          <Column id="ready" items={board.data?.ready ?? []} numberClass="text-[88px] leading-none" className="bg-peach p-10" fresh={fresh} />
        </main>
      )}
    </div>
  )
}

function Column({ id, items, numberClass, className, fresh }: { id: 'preparing' | 'ready'; items: Item[]; numberClass: string; className: string; fresh: Set<string> }) {
  return (
    <section aria-labelledby={`board-${id}`} className={`overflow-hidden ${className}`}>
      <h2 id={`board-${id}`} className="mb-8">
        <span className="block text-6xl font-extrabold">{kg(`board.${id}`)}</span>{' '}
        <span className="block text-4xl font-semibold text-muted">{ru(`board.${id}`)}</span>
      </h2>
      <ul className="grid grid-cols-3 gap-6" aria-live={id === 'ready' ? 'polite' : undefined}>
        {items.map((item) => (
          <li key={keyOf(item)} className={`rounded-2xl px-4 py-3 text-center font-extrabold tabular-nums ${numberClass} ${fresh.has(keyOf(item)) ? 'bg-brand text-cream' : ''}`}>
            {item.orderNumber}
          </li>
        ))}
      </ul>
    </section>
  )
}

/** Номера, появившиеся в «Готово» после первой загрузки, — на 10 с. */
function useFreshReady(ready: Item[] | undefined): Set<string> {
  const seen = useRef<Set<string> | null>(null)
  const [fresh, setFresh] = useState<Set<string>>(new Set())
  useEffect(() => {
    if (!ready) return
    const keys = ready.map(keyOf)
    const added = seen.current ? keys.filter((k) => !seen.current!.has(k)) : []
    seen.current = new Set(keys)
    if (added.length === 0) return
    setFresh((cur) => new Set([...cur, ...added]))
    const timer = setTimeout(() => setFresh((cur) => new Set([...cur].filter((k) => !added.includes(k)))), HIGHLIGHT_MS)
    return () => clearTimeout(timer)
  }, [ready])
  return fresh
}

function useClock(): string {
  const format = () => new Date().toLocaleTimeString('ru-RU', { hour: '2-digit', minute: '2-digit', timeZone: 'Asia/Bishkek' })
  const [now, setNow] = useState(format)
  useEffect(() => {
    const timer = setInterval(() => setNow(format()), 15_000)
    return () => clearInterval(timer)
  }, [])
  return now
}
