import { useTranslation } from 'react-i18next'
import type { Schemas } from '../../api/client'
import { useLocalized } from '../../components/useLocalized'
import { fromCents, toCents } from './money'
import { toggleOption, type Selection } from './modifiers'

/** Группы модификаторов блюда: SINGLE — радио, MULTI — флажки. Общие для карточки блюда и выбора в комбо. */
export function ModifierFields({ groups, selection, invalid, onChange, namePrefix = 'group' }: {
  groups: Schemas['ModifierGroup'][]
  selection: Selection
  invalid: number[]
  onChange: (update: (s: Selection) => Selection) => void
  namePrefix?: string
}) {
  const { t } = useTranslation()
  const l = useLocalized()
  return (
    <>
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
                  name={`${namePrefix}-${group.id}`}
                  checked={chosen.includes(option.id)}
                  disabled={!option.available}
                  onChange={() => onChange((s) => toggleOption(s, group, option.id))}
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
    </>
  )
}
