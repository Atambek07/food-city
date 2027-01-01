import { useState, type ReactNode } from 'react'
import { NavLink, Navigate, Route, Routes } from 'react-router'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type Schemas } from '../../api/client'
import { useLocalized } from '../../components/useLocalized'
import { decimalInput } from '../menu/money'
import { AdminCrud } from '../admin/AdminCrud'
import { CheckField, SelectField, TextField } from '../admin/Fields'
import { StaffShell } from '../staff/StaffShell'
import { ManagerTabs } from './ManageCooksPage'
import { problemText } from '../../api/problem'

type Category = Schemas['Category']
type Dish = Schemas['Dish']
type Combo = Schemas['Combo']
type DishForm = Omit<Schemas['DishRequest'], 'tags' | 'weight' | 'allergens'> & { allergens: string; ingredientsKg: string; ingredientsRu: string; tags: string; weight: string; descKg: string; descRu: string }

const STATIONS = ['HOT', 'COLD', 'GRILL', 'BAKERY', 'PIZZA', 'KITCHEN'] as const
const sub = ({ isActive }: { isActive: boolean }) => `btn ${isActive ? 'btn-primary' : 'btn-secondary'}`

/** Поля названия KG/RU — во всех формах меню. */
function NameFields({ value, onChange, labelKg, labelRu }: { value: { kg: string; ru: string }; onChange: (v: { kg: string; ru: string }) => void; labelKg: string; labelRu: string }) {
  return (
    <>
      <TextField label={labelKg} value={value.kg} onChange={(kg) => onChange({ ...value, kg })} required maxLength={200} />
      <TextField label={labelRu} value={value.ru} onChange={(ru) => onChange({ ...value, ru })} required maxLength={200} />
    </>
  )
}

function useCategories() {
  return useQuery({ queryKey: ['admin', '/api/manage/categories', ''], queryFn: () => api<Category[]>('core', '/api/manage/categories') })
}

function useDishes() {
  return useQuery({ queryKey: ['admin', '/api/manage/dishes', ''], queryFn: () => api<Dish[]>('core', '/api/manage/dishes') })
}

/**
 * Меню своей точки у менеджера /manage/menu/* (ТЗ §4 «меню своей точки», С8; AT-13b): категории, блюда (фото, стоп-лист,
 * расписание), модификаторы и комбо. Точку ставит сервер из токена; кэш меню гостя сбрасывает сервер.
 */
export function ManageMenuPage() {
  const { t } = useTranslation()
  return (
    <StaffShell title={t('manage.menu')} actions={<ManagerTabs />}>
      <div className="p-4 lg:p-8">
        <nav aria-label={t('manage.menuSections')} className="mb-4 flex flex-wrap gap-2">
          <NavLink to="categories" className={sub}>{t('manage.categories')}</NavLink>
          <NavLink to="dishes" className={sub}>{t('manage.dishes')}</NavLink>
          <NavLink to="modifiers" className={sub}>{t('manage.modifiers')}</NavLink>
          <NavLink to="combos" className={sub}>{t('menu.combos')}</NavLink>
        </nav>
        <Routes>
          <Route index element={<Navigate to="categories" replace />} />
          <Route path="categories" element={<CategoriesSection />} />
          <Route path="dishes" element={<DishesSection />} />
          <Route path="modifiers" element={<ModifiersSection />} />
          <Route path="combos" element={<CombosSection />} />
        </Routes>
      </div>
    </StaffShell>
  )
}

function CategoriesSection() {
  const { t } = useTranslation()
  const l = useLocalized()
  return (
    <AdminCrud<Category, Schemas['CategoryRequest']>
      title={t('manage.categories')}
      path="/api/manage/categories"
      columns={[
        { header: t('admin.name'), cell: (c) => l(c.name) },
        { header: t('manage.station'), cell: (c) => (c.station ? t(`station.${c.station}`) : t('manage.noStation')) },
        { header: t('admin.sortOrder'), cell: (c) => c.sortOrder },
      ]}
      empty={{ name: { kg: '', ru: '' }, station: 'KITCHEN', sortOrder: 0 }}
      toRequest={(c) => ({ name: c.name, station: c.station ?? null, sortOrder: c.sortOrder })}
      form={(c, set) => (
        <>
          <NameFields value={c.name} onChange={(name) => set({ name })} labelKg={t('admin.nameKg')} labelRu={t('admin.nameRu')} />
          <SelectField label={t('manage.station')} value={c.station ?? ''} onChange={(v) => set({ station: (v || null) as Category['station'] })}>
            <option value="">{t('manage.noStation')}</option>
            {STATIONS.map((s) => <option key={s} value={s}>{t(`station.${s}`)}</option>)}
          </SelectField>
          <TextField label={t('admin.sortOrder')} type="number" value={c.sortOrder} onChange={(v) => set({ sortOrder: Number(v) })} />
        </>
      )}
    />
  )
}

function DishesSection() {
  const { t } = useTranslation()
  const l = useLocalized()
  const categories = useCategories()
  const [categoryId, setCategoryId] = useState('')
  return (
    <AdminCrud<Dish, DishForm>
      title={t('manage.dishes')}
      path="/api/manage/dishes"
      listQuery={categoryId ? `?categoryId=${categoryId}` : ''}
      filters={
        <SelectField label={t('manage.category')} value={categoryId} onChange={setCategoryId}>
          <option value="">{t('manage.allCategories')}</option>
          {categories.data?.map((c) => <option key={c.id} value={c.id}>{l(c.name)}</option>)}
        </SelectField>
      }
      columns={[
        { header: t('admin.name'), cell: (d) => l(d.name) },
        { header: t('manage.price'), cell: (d) => t('money', { value: Number(d.price) }) },
        { header: t('manage.schedule'), cell: (d) => (d.availableFrom || d.availableTo ? `${d.availableFrom ?? '00:00'}–${d.availableTo ?? '24:00'}` : t('manage.allDay')) },
        { header: t('manage.available'), cell: (d) => (d.available ? t('admin.yes') : t('manage.onStop')) },
      ]}
      rowActions={(d) => <><StopToggle path={`/api/manage/dishes/${d.id}/availability`} available={d.available} name={l(d.name)} /><PhotoUpload dish={d} /></>}
      empty={{ categoryId: categories.data?.[0]?.id ?? 0, name: { kg: '', ru: '' }, descKg: '', descRu: '', ingredientsKg: '', ingredientsRu: '', allergens: '', isNew: false, isRecommended: false, price: '', weight: '', prepMinutes: 10, tags: '', available: true, availableFrom: null, availableTo: null }}
      toRequest={(d) => ({
        categoryId: d.categoryId, name: d.name, descKg: d.description?.kg ?? '', descRu: d.description?.ru ?? '', price: d.price, weight: d.weight ?? '',
        ingredientsKg: d.ingredients?.kg ?? '', ingredientsRu: d.ingredients?.ru ?? '',
        allergens: (d.allergens ?? []).join(', '), isNew: !!d.isNew, isRecommended: !!d.isRecommended,
        prepMinutes: d.prepMinutes, tags: d.tags.join(', '), available: d.available, availableFrom: d.availableFrom ?? null, availableTo: d.availableTo ?? null, version: d.version,
      })}
      // описание — оба языка или ничего; теги — коды через запятую; пустое время окна — null
      beforeSave={({ descKg, descRu, ingredientsKg, ingredientsRu, allergens, tags, weight, ...d }) => ({
        ...d,
        ingredients: ingredientsKg.trim() || ingredientsRu.trim() ? { kg: ingredientsKg.trim(), ru: ingredientsRu.trim() } : null,
        allergens: allergens.split(',').map((label) => label.trim()).filter(Boolean),
        description: descKg.trim() || descRu.trim() ? { kg: descKg.trim(), ru: descRu.trim() } : null,
        weight: weight.trim() || null,
        tags: tags.split(',').map((s) => s.trim()).filter(Boolean),
        availableFrom: d.availableFrom || null,
        availableTo: d.availableTo || null,
      }) as unknown as DishForm}
      form={(d, set) => (
        <>
          <SelectField label={t('manage.category')} value={d.categoryId} onChange={(v) => set({ categoryId: Number(v) })} required>
            {categories.data?.map((c) => <option key={c.id} value={c.id}>{l(c.name)}</option>)}
          </SelectField>
          <TextField label={t('manage.price')} inputMode="decimal" value={d.price} onChange={(price) => set({ price: decimalInput(price) })} required pattern="\d{1,8}(\.\d{1,2})?" />
          <NameFields value={d.name} onChange={(name) => set({ name })} labelKg={t('admin.nameKg')} labelRu={t('admin.nameRu')} />
          <TextField label={t('manage.descKg')} value={d.descKg} onChange={(descKg) => set({ descKg })} maxLength={1000} />
          <TextField label={t('manage.descRu')} value={d.descRu} onChange={(descRu) => set({ descRu })} maxLength={1000} />
          <TextField label={t('manage.ingredientsKg')} value={d.ingredientsKg} onChange={(ingredientsKg) => set({ ingredientsKg })} maxLength={1000} />
          <TextField label={t('manage.ingredientsRu')} value={d.ingredientsRu} onChange={(ingredientsRu) => set({ ingredientsRu })} maxLength={1000} />
          <TextField label={t('manage.allergens')} value={d.allergens} onChange={(allergens) => set({ allergens })} />
          <CheckField label={t('manage.isNew')} checked={d.isNew} onChange={(isNew) => set({ isNew })} />
          <CheckField label={t('manage.isRecommended')} checked={d.isRecommended} onChange={(isRecommended) => set({ isRecommended })} />
          <TextField label={t('manage.weight')} value={d.weight} onChange={(weight) => set({ weight })} maxLength={50} />
          <TextField label={t('manage.prepMinutes')} type="number" min={1} value={d.prepMinutes} onChange={(v) => set({ prepMinutes: Number(v) })} required />
          <TextField label={t('manage.tags')} value={d.tags} onChange={(tags) => set({ tags })} placeholder="spicy, vegetarian" />
          <TextField label={t('manage.from')} type="time" value={d.availableFrom ?? ''} onChange={(v) => set({ availableFrom: v || null })} />
          <TextField label={t('manage.to')} type="time" value={d.availableTo ?? ''} onChange={(v) => set({ availableTo: v || null })} />
          <CheckField label={t('manage.available')} checked={d.available} onChange={(available) => set({ available })} />
        </>
      )}
    />
  )
}

/** Стоп-лист одной кнопкой (PATCH …/availability): повар и менеджер своей точки. */
export function StopToggle({ path, available, name, onDone }: { path: string; available: boolean; name: string; onDone?: () => void }) {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const toggle = useMutation({
    mutationFn: () => api('core', path, { method: 'PATCH', body: JSON.stringify({ available: !available }) }),
    onSuccess: () => {
      onDone?.()
      return queryClient.invalidateQueries({ queryKey: ['admin'] })
    },
  })
  return (
    <button type="button" disabled={toggle.isPending} onClick={() => toggle.mutate()} className="btn btn-secondary"
      aria-label={available ? t('manage.stopOne', { name }) : t('manage.returnOne', { name })}>
      {available ? t('manage.stop') : t('manage.return')}
    </button>
  )
}

/** Фото блюда: JPEG/PNG/WebP до 5 МБ (POST multipart /api/manage/dishes/{id}/image). */
function PhotoUpload({ dish }: { dish: Dish }) {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const upload = useMutation({
    mutationFn: (file: File) => {
      const body = new FormData()
      body.append('file', file)
      return api('core', `/api/manage/dishes/${dish.id}/image`, { method: 'POST', body })
    },
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['admin'] }),
  })
  return (
    <label className="btn btn-secondary cursor-pointer">
      {upload.isPending ? '…' : t('manage.photo')}
      <input type="file" accept="image/jpeg,image/png,image/webp" className="sr-only" aria-label={t('manage.photoFor', { name: dish.name.ru })}
        onChange={(e) => e.target.files?.[0] && upload.mutate(e.target.files[0])} />
      {upload.error && <span role="alert" className="ml-2 text-st-cancel-ink">{problemText(upload.error, t)}</span>}
    </label>
  )
}

function ModifiersSection() {
  const { t } = useTranslation()
  const l = useLocalized()
  const dishes = useDishes()
  const [dishId, setDishId] = useState('')
  const [groupId, setGroupId] = useState('')
  const groups = useQuery({
    queryKey: ['admin', '/api/manage/modifier-groups', `?dishId=${dishId}`],
    queryFn: () => api<Schemas['ModifierGroup'][]>('core', `/api/manage/modifier-groups?dishId=${dishId}`),
    enabled: !!dishId,
  })
  return (
    <div className="grid gap-6">
      <SelectField label={t('manage.dish')} value={dishId} onChange={(v) => { setDishId(v); setGroupId('') }}>
        <option value="">{t('manage.chooseDish')}</option>
        {dishes.data?.map((d) => <option key={d.id} value={d.id}>{l(d.name)}</option>)}
      </SelectField>
      {dishId && (
        <AdminCrud<Schemas['ModifierGroup'], Schemas['ModifierGroupRequest']>
          title={t('manage.groups')}
          path="/api/manage/modifier-groups"
          listQuery={`?dishId=${dishId}`}
          columns={[
            { header: t('admin.name'), cell: (g) => l(g.name) },
            { header: t('manage.groupType'), cell: (g) => t(`manage.type${g.type}`) },
            { header: t('manage.minMax'), cell: (g) => `${g.minSelect}–${g.maxSelect}${g.required ? ` · ${t('dish.required')}` : ''}` },
          ]}
          rowActions={(g) => <button type="button" className="btn btn-secondary" onClick={() => setGroupId(String(g.id))}>{t('manage.options')}</button>}
          empty={{ dishId: Number(dishId), name: { kg: '', ru: '' }, type: 'SINGLE', minSelect: 1, maxSelect: 1, required: true, sortOrder: 0 }}
          toRequest={(g) => ({ dishId: g.dishId, name: g.name, type: g.type, minSelect: g.minSelect, maxSelect: g.maxSelect, required: g.required, sortOrder: g.sortOrder })}
          form={(g, set) => (
            <>
              <NameFields value={g.name} onChange={(name) => set({ name })} labelKg={t('admin.nameKg')} labelRu={t('admin.nameRu')} />
              <SelectField label={t('manage.groupType')} value={g.type} onChange={(v) => set(v === 'SINGLE' ? { type: 'SINGLE', maxSelect: 1 } : { type: 'MULTI' })}>
                <option value="SINGLE">{t('manage.typeSINGLE')}</option>
                <option value="MULTI">{t('manage.typeMULTI')}</option>
              </SelectField>
              <TextField label={t('manage.minSelect')} type="number" min={0} value={g.minSelect} onChange={(v) => set({ minSelect: Number(v) })} />
              <TextField label={t('manage.maxSelect')} type="number" min={1} value={g.maxSelect} onChange={(v) => set({ maxSelect: Number(v) })} disabled={g.type === 'SINGLE'} />
              <CheckField label={t('dish.required')} checked={g.required} onChange={(required) => set({ required })} />
            </>
          )}
        />
      )}
      {dishId && groupId && groups.data?.some((g) => String(g.id) === groupId) && (
        <AdminCrud<Schemas['ModifierOption'], Schemas['ModifierOptionRequest']>
          title={`${t('manage.options')}: ${l(groups.data.find((g) => String(g.id) === groupId)!.name)}`}
          path="/api/manage/modifier-options"
          listQuery={`?groupId=${groupId}`}
          columns={[
            { header: t('admin.name'), cell: (o) => l(o.name) },
            { header: t('manage.priceDelta'), cell: (o) => `+${t('money', { value: Number(o.priceDelta) })}` },
            { header: t('manage.available'), cell: (o) => (o.available ? t('admin.yes') : t('manage.onStop')) },
          ]}
          rowActions={(o) => <StopToggle path={`/api/manage/modifier-options/${o.id}/availability`} available={o.available} name={l(o.name)} />}
          empty={{ groupId: Number(groupId), name: { kg: '', ru: '' }, priceDelta: '0', available: true, sortOrder: 0 }}
          toRequest={(o) => ({ groupId: o.groupId, name: o.name, priceDelta: o.priceDelta, available: o.available, sortOrder: o.sortOrder })}
          form={(o, set) => (
            <>
              <NameFields value={o.name} onChange={(name) => set({ name })} labelKg={t('admin.nameKg')} labelRu={t('admin.nameRu')} />
              <TextField label={t('manage.priceDelta')} inputMode="decimal" value={o.priceDelta} onChange={(priceDelta) => set({ priceDelta: decimalInput(priceDelta) })} required pattern="\d{1,8}(\.\d{1,2})?" />
              <TextField label={t('admin.sortOrder')} type="number" value={o.sortOrder} onChange={(v) => set({ sortOrder: Number(v) })} />
            </>
          )}
        />
      )}
    </div>
  )
}

function CombosSection() {
  const { t } = useTranslation()
  const l = useLocalized()
  const dishes = useDishes()
  const dishName = (id: number) => { const d = dishes.data?.find((x) => x.id === id); return d ? l(d.name) : `#${id}` }
  return (
    <AdminCrud<Combo, Schemas['ComboRequest']>
      title={t('menu.combos')}
      path="/api/manage/combos"
      columns={[
        { header: t('admin.name'), cell: (c) => l(c.name) },
        { header: t('manage.price'), cell: (c) => t('money', { value: Number(c.price) }) },
        { header: t('manage.schedule'), cell: (c) => (c.activeFrom || c.activeTo ? `${c.activeFrom ?? '00:00'}–${c.activeTo ?? '24:00'}` : t('manage.allDay')) },
        { header: t('manage.slots'), cell: (c) => c.slots.map((s) => `${l(s.name)}: ${s.dishIds.map(dishName).join(', ')}`).join(' · ') },
      ]}
      empty={{ name: { kg: '', ru: '' }, price: '', activeFrom: null, activeTo: null, imageUrl: null, slots: [{ name: { kg: '', ru: '' }, sortOrder: 0, dishIds: [] }] }}
      toRequest={(c) => ({ name: c.name, price: c.price, activeFrom: c.activeFrom ?? null, activeTo: c.activeTo ?? null, imageUrl: c.imageUrl ?? null, slots: c.slots.map((s) => ({ name: s.name, sortOrder: s.sortOrder, dishIds: s.dishIds })) })}
      beforeSave={(c) => ({ ...c, activeFrom: c.activeFrom || null, activeTo: c.activeTo || null })}
      form={(c, set) => (
        <>
          <NameFields value={c.name} onChange={(name) => set({ name })} labelKg={t('admin.nameKg')} labelRu={t('admin.nameRu')} />
          <TextField label={t('manage.price')} inputMode="decimal" value={c.price} onChange={(price) => set({ price: decimalInput(price) })} required pattern="\d{1,8}(\.\d{1,2})?" />
          <span />
          <TextField label={t('manage.from')} type="time" value={c.activeFrom ?? ''} onChange={(v) => set({ activeFrom: v || null })} />
          <TextField label={t('manage.to')} type="time" value={c.activeTo ?? ''} onChange={(v) => set({ activeTo: v || null })} />
          {c.slots.map((slot, i) => (
            <SlotEditor key={i} index={i} slot={slot} dishes={dishes.data ?? []}
              onChange={(next) => set({ slots: c.slots.map((s, j) => (j === i ? next : s)) })}
              onRemove={c.slots.length > 1 ? () => set({ slots: c.slots.filter((_, j) => j !== i) }) : undefined} />
          ))}
          <button type="button" className="btn btn-secondary sm:col-span-2" onClick={() => set({ slots: [...c.slots, { name: { kg: '', ru: '' }, sortOrder: c.slots.length, dishIds: [] }] })}>
            {t('manage.addSlot')}
          </button>
        </>
      )}
    />
  )
}

function SlotEditor({ index, slot, dishes, onChange, onRemove }: { index: number; slot: Schemas['ComboSlot']; dishes: Dish[]; onChange: (s: Schemas['ComboSlot']) => void; onRemove?: () => void }): ReactNode {
  const { t } = useTranslation()
  const l = useLocalized()
  return (
    <fieldset className="grid gap-2 rounded-xl border border-st-new p-3 sm:col-span-2 sm:grid-cols-2">
      <legend className="px-1 font-semibold">{t('manage.slot', { n: index + 1 })}</legend>
      <NameFields value={slot.name} onChange={(name) => onChange({ ...slot, name })} labelKg={t('manage.slotNameKg')} labelRu={t('manage.slotNameRu')} />
      <div className="flex flex-wrap gap-x-4 sm:col-span-2">
        {dishes.map((d) => (
          <CheckField key={d.id} label={l(d.name)} checked={slot.dishIds.includes(d.id)}
            onChange={(on) => onChange({ ...slot, dishIds: on ? [...slot.dishIds, d.id] : slot.dishIds.filter((id) => id !== d.id) })} />
        ))}
      </div>
      {onRemove && <button type="button" className="btn btn-secondary" onClick={onRemove}>{t('manage.removeSlot')}</button>}
    </fieldset>
  )
}
