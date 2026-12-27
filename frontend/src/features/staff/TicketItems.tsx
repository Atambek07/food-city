import type { OrderSchemas } from '../../api/client'
import { useLocalized } from '../../components/useLocalized'

/** Позиции подзаказа: количество крупно, варианты и комментарий мельче, готовые цехом — зачёркнуты. */
export function TicketItems({ items }: { items: OrderSchemas['OrderItem'][] }) {
  const l = useLocalized()
  return (
    <ul className="mt-2 grid gap-1">
      {items.map((item, i) => (
        <li key={item.id ?? i} className={item.readyAt ? 'line-through opacity-70' : ''}>
          <span className="font-semibold">{item.qty} × </span>
          {l(item.name)}
          {item.modifiers.length > 0 && <span className="block pl-6 text-sm opacity-80">{item.modifiers.map((m) => m.optionName).join(', ')}</span>}
          {item.comment && <span className="block pl-6 text-sm italic opacity-80">«{item.comment}»</span>}
        </li>
      ))}
    </ul>
  )
}
