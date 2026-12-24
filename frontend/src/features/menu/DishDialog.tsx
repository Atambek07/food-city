import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Schemas } from '../../api/client'
import { useLocalized } from '../../components/useLocalized'
import { useCart, type CartState } from '../../stores/cart'
import { fromCents, toCents } from './money'
import { invalidGroups, priceWithOptions, toggleOption, type Selection } from './modifiers'

/** Карточка блюда: варианты модификаторов (SINGLE — радио, MULTI — флажки) и кнопка «В корзину». */
export function DishDialog({ dish, venueSlug, onClose, onAdd }: { dish: Schemas['Dish']; venueSlug: string; onClose: () => void; onAdd?: CartState['add'] }) {
  const { t } = useTranslation()
  const l = useLocalized()
  const guestAdd = useCart((s) => s.add)
  const add = onAdd ?? guestAdd // экран сотрудника передаёт свою корзину
  const [selection, setSelection] = useState<Selection>({})
  const groups = dish.modifierGroups
  const invalid = invalidGroups(groups, selection)
  const unitCents = priceWithOptions(toCents(dish.price), groups, selection, toCents)

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose()
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])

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
    <div className="fixed inset-0 z-20 flex items-end justify-center bg-black/40 sm:items-center" onClick={onClose}>
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby="dish-title"
        className="max-h-[90dvh] w-full max-w-md overflow-y-auto rounded-t-2xl bg-cream p-4 sm:rounded-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-start justify-between gap-2">
          <h2 id="dish-title" className="text-xl font-bold">{l(dish.name)}</h2>
          <button type="button" onClick={onClose} aria-label={t('dish.close')} className="px-2 text-2xl leading-none">×</button>
        </div>
        {dish.description && <p className="mt-1 text-muted">{l(dish.description)}</p>}

        {groups.map((group) => {
          const chosen = selection[group.id] ?? []
          const inputType = group.type === 'SINGLE' ? 'radio' : 'checkbox'
          return (
            <fieldset key={group.id} className="mt-4">
              <legend className="font-semibold">
                {l(group.name)}{' '}
                <span className={`text-sm ${invalid.includes(group.id) ? 'text-brand' : 'text-muted'}`}>
                  {group.required ? t('dish.required') : group.type === 'MULTI' ? t('dish.chooseUpTo', { max: group.maxSelect }) : ''}
                </span>
              </legend>
              {group.options.map((option) => (
                <label key={option.id} className={`mt-1 flex items-center gap-2 ${option.available ? '' : 'opacity-50'}`}>
                  <input
                    type={inputType}
                    name={`group-${group.id}`}
                    checked={chosen.includes(option.id)}
                    disabled={!option.available}
                    onChange={() => setSelection((s) => toggleOption(s, group, option.id))}
                  />
                  <span className="flex-1">{l(option.name)}</span>
                  {toCents(option.priceDelta) !== 0 && (
                    <span className="text-sm">+{t('money', { value: fromCents(toCents(option.priceDelta)) })}</span>
                  )}
                </label>
              ))}
            </fieldset>
          )
        })}

        <button
          type="button"
          disabled={invalid.length > 0}
          onClick={submit}
          className="mt-5 w-full rounded-xl bg-brand py-3 font-semibold text-cream disabled:opacity-50"
        >
          {t('dish.add', { price: t('money', { value: fromCents(unitCents) }) })}
        </button>
      </div>
    </div>
  )
}
