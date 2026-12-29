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

type Dish = Schemas['Dish']

/**
 * Комбо (AT-14a): в каждом слоте гость выбирает одно блюдо (и его обязательные варианты). Цена — цена комбо плюс
 * доплаты вариантов; итог пересчитает сервер. Блюда слотов берутся из того же меню (в слоте только видимые и доступные).
 */
export function ComboDialog({ combo, dishes, venueSlug, onClose, onAdd }: {
  combo: Schemas['Combo']
  dishes: Map<number, Dish>
  venueSlug: string
  onClose: () => void
  onAdd?: CartState['add']
}) {
  const { t } = useTranslation()
  const l = useLocalized()
  const table = useCurrentTable()
  const guestAdd = useCart((s) => s.add)
  const add = onAdd ?? guestAdd
  const slots = [...combo.slots].sort((a, b) => a.sortOrder - b.sortOrder)
  // по слоту: выбранное блюдо и его варианты; если в слоте одно блюдо — оно выбрано сразу
  const [picked, setPicked] = useState<{ dishId?: number; selection: Selection }[]>(() =>
    slots.map((slot) => ({ dishId: slot.dishIds.length === 1 ? slot.dishIds[0] : undefined, selection: {} })),
  )
  const chosenDishes = picked.map((p) => (p.dishId != null ? dishes.get(p.dishId) : undefined))
  const ready = chosenDishes.every((dish, i) => dish && invalidGroups(dish.modifierGroups, picked[i].selection).length === 0)
  const unitCents = chosenDishes.reduce(
    (sum, dish, i) => sum + (dish ? priceWithOptions(0, dish.modifierGroups, picked[i].selection, toCents) : 0),
    toCents(combo.price),
  )

  function submit() {
    const items = chosenDishes.map((dish, i) => {
      const options = dish!.modifierGroups.flatMap((g) => g.options.filter((o) => (picked[i].selection[g.id] ?? []).includes(o.id)))
      return { dish: dish!, options }
    })
    add({
      venueSlug,
      dishId: items[0].dish.id,
      name: combo.name,
      optionIds: [],
      optionNames: items.flatMap(({ dish, options }) => [dish.name, ...options.map((o) => o.name)]),
      unitCents,
      comboId: combo.id,
      comboItems: items.map(({ dish, options }) => ({ dishId: dish.id, optionIds: options.map((o) => o.id) })),
    })
    onClose()
  }

  return (
    <Sheet titleId="combo-title" title={l(combo.name)} onClose={onClose}>
        {slots.map((slot, i) => {
          const dish = chosenDishes[i]
          return (
            <fieldset key={slot.id ?? i} className="mt-4">
              <legend className="font-semibold">{l(slot.name)}</legend>
              {slot.dishIds.map((dishId) => dishes.get(dishId)).filter((d): d is Dish => !!d).map((option) => (
                <label key={option.id} className="mt-1 flex items-center gap-2">
                  <input
                    type="radio"
                    name={`slot-${i}`}
                    checked={picked[i].dishId === option.id}
                    onChange={() => setPicked((p) => p.map((s, j) => (j === i ? { dishId: option.id, selection: {} } : s)))}
                  />
                  <span className="flex-1">{l(option.name)}</span>
                </label>
              ))}
              {dish && dish.modifierGroups.length > 0 && (
                <div className="ml-6">
                  <ModifierFields
                    groups={dish.modifierGroups}
                    selection={picked[i].selection}
                    invalid={invalidGroups(dish.modifierGroups, picked[i].selection)}
                    namePrefix={`slot-${i}-group`}
                    onChange={(update) => setPicked((p) => p.map((s, j) => (j === i ? { ...s, selection: update(s.selection) } : s)))}
                  />
                </div>
              )}
            </fieldset>
          )
        })}
        {(!table || onAdd) && <button
          type="button"
          disabled={!ready}
          onClick={submit}
          className="btn btn-primary mt-5 w-full"
        >
          {t('dish.add', { price: t('money', { value: fromCents(unitCents) }) })}
        </button>}
    </Sheet>
  )
}
