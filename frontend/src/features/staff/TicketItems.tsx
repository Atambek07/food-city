import type { OrderSchemas } from '../../api/client'
import { useLocalized } from '../../components/useLocalized'

/**
 * Позиции подзаказа: количество крупно, варианты и комментарий мельче, готовые цехом — зачёркнуты.
 * {@code onReady} (кухня, R3b): неготовая позиция — кнопка «готово» для одной позиции.
 */
export function TicketItems({ items, onReady, readyLabel }: { items: OrderSchemas['OrderItem'][]; onReady?: (itemId: number) => void; readyLabel?: string }) {
  const l = useLocalized()
  return (
    <ul className="mt-2 grid gap-1">
      {items.map((item, i) => {
        const body = (
          <>
            <span className="font-semibold">{item.qty} × </span>
            {l(item.name)}
            {item.modifiers.length > 0 && <span className="block pl-6 text-sm opacity-80">{item.modifiers.map((m) => m.optionName).join(', ')}</span>}
            {item.comment && <span className="block pl-6 text-sm italic opacity-80">«{item.comment}»</span>}
          </>
        )
        return (
          <li key={item.id ?? i} className={item.readyAt ? 'line-through opacity-70' : ''}>
            {onReady && !item.readyAt && item.id != null ? (
              <button type="button" aria-label={`${readyLabel ?? ''} ${l(item.name)}`.trim()} onClick={() => onReady(item.id!)} className="min-h-11 w-full rounded-lg px-1 text-left hover:bg-white/10">
                {body}
              </button>
            ) : body}
          </li>
        )
      })}
    </ul>
  )
}
