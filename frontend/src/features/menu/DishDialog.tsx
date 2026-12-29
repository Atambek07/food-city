import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Schemas } from '../../api/client'
import { useLocalized } from '../../components/useLocalized'
import { useCurrentTable } from '../../stores/table'
import { useCart, type CartState } from '../../stores/cart'
import { fromCents, toCents } from './money'
import { invalidGroups, priceWithOptions, type Selection } from './modifiers'
import { ModifierFields } from './ModifierFields'
import { Sheet } from '../../components/Sheet'
import { DishHero } from '../../components/DishPhoto'

/** Карточка блюда: варианты модификаторов (SINGLE — радио, MULTI — флажки) и кнопка «В корзину». */
export function DishDialog({ dish, venueSlug, onClose, onAdd }: { dish: Schemas['Dish']; venueSlug: string; onClose: () => void; onAdd?: CartState['add'] }) {
  const { t } = useTranslation()
  const l = useLocalized()
  const table = useCurrentTable()
  const guestAdd = useCart((s) => s.add)
  const add = onAdd ?? guestAdd // экран сотрудника передаёт свою корзину
  const [selection, setSelection] = useState<Selection>({})
  const groups = dish.modifierGroups
  const invalid = invalidGroups(groups, selection)
  const unitCents = priceWithOptions(toCents(dish.price), groups, selection, toCents)


  function submit() {
    const chosen = groups.flatMap((g) => g.options.filter((o) => (selection[g.id] ?? []).includes(o.id)))
    add({
      venueSlug,
      dishId: dish.id,
      name: dish.name,
      optionIds: chosen.map((o) => o.id),
      optionNames: chosen.map((o) => o.name),
      unitCents,
    })
    onClose()
  }

  return (
    <Sheet titleId="dish-title" title={l(dish.name)} onClose={onClose}>
        <DishHero url={dish.imageUrl} />
        {dish.weight && <p className="text-sm text-muted tabular-nums">{dish.weight}</p>}
        {dish.description && <p className="mt-1 text-muted">{l(dish.description)}</p>}

        <ModifierFields groups={groups} selection={selection} invalid={invalid} onChange={setSelection} />

        {(!table || onAdd) && <button
          type="button"
          disabled={invalid.length > 0}
          onClick={submit}
          className="btn btn-primary mt-5 w-full"
        >
          {t('dish.add', { price: t('money', { value: fromCents(unitCents) }) })}
        </button>}
    </Sheet>
  )
}
