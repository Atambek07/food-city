import type { Schemas } from '../../api/client'

type Group = Schemas['ModifierGroup']

/** Выбор по группам: id группы → id выбранных вариантов. */
export type Selection = Record<number, number[]>

/** Переключить вариант: в SINGLE заменяет выбор, в MULTI добавляет/убирает, но не больше maxSelect. */
export function toggleOption(selection: Selection, group: Group, optionId: number): Selection {
  const current = selection[group.id] ?? []
  if (group.type === 'SINGLE') {
    return { ...selection, [group.id]: current[0] === optionId && !group.required ? [] : [optionId] }
  }
  if (current.includes(optionId)) {
    return { ...selection, [group.id]: current.filter((id) => id !== optionId) }
  }
  if (current.length >= group.maxSelect) return selection
  return { ...selection, [group.id]: [...current, optionId] }
}

/** Группы, где выбор не проходит min/required — кнопку «В корзину» блокируем. Сервер проверяет то же самое в quote. */
export function invalidGroups(groups: Group[], selection: Selection): number[] {
  return groups
    .filter((group) => {
      const count = (selection[group.id] ?? []).length
      const min = group.required ? Math.max(group.minSelect, 1) : group.minSelect
      return count < min || count > group.maxSelect
    })
    .map((group) => group.id)
}

/** Цена блюда с выбранными вариантами, в тыйынах. */
export function priceWithOptions(basePriceCents: number, groups: Group[], selection: Selection, toCents: (m: string) => number): number {
  let total = basePriceCents
  for (const group of groups) {
    for (const option of group.options) {
      if ((selection[group.id] ?? []).includes(option.id)) total += toCents(option.priceDelta)
    }
  }
  return total
}
