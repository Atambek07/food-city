import { AssignmentsSection } from './AssignmentsSection'
import { SEAT_TYPES } from './seatTypes'
import { LayoutEditor } from './layout/LayoutEditor'
import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link, Navigate, NavLink, Route, Routes } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type Schemas } from '../../api/client'
import { useClaims } from '../../auth/RequireRole'
import { useLocalized } from '../../components/useLocalized'
import { StaffShell } from '../staff/StaffShell'
import { ROLES } from '../staff/roles'
import { AdminReviewsSection } from '../reviews/Reviews'
import { AdminCrud } from './AdminCrud'
import { AnalyticsSection } from './AnalyticsSection'
import { OrdersSection } from './OrdersSection'
import { CheckField, SelectField, TextField } from './Fields'
import { QrDialog, QrPdfButton } from './QrDialog'

const SECTIONS = ['venues', 'users', 'halls', 'zones', 'tables', 'assignments', 'orders', 'analytics', 'reviews'] as const

/** Справочники для выпадающих списков — тот же ключ, что у списка раздела, поэтому обновляются вместе. */
function useAdminList<T>(path: string) {
  return useQuery({ queryKey: ['admin', path, ''], queryFn: () => api<T[]>('core', path) }).data ?? []
}

/**
 * Админка /admin/* (ТЗ §6.13, дизайн V2-Admin, V2-AdminTables): точки, сотрудники, залы, зоны брони, столы + QR стола.
 * ⚠ Редактор схемы зала из V2-AdminTables (сетка, ориентиры, тип места) — нет полей и операций в API.
 * Остальные разделы (курьеры, баннеры, настройки…) — в своих задачах.
 */
export function AdminPage() {
  const { t } = useTranslation()
  return (
    <StaffShell title={t('admin.title')} actions={<Link to="/floor" className="btn border border-cream/60">{t('floor.title')}</Link>}>
      <div className="grid gap-4 p-4 md:grid-cols-[14rem_1fr] lg:p-8">
        <nav aria-label={t('admin.sections')} className="no-print flex gap-1 overflow-x-auto md:flex-col">
          {SECTIONS.map((s) => (
            <NavLink key={s} to={`/admin/${s}`} className={({ isActive }) => `flex min-h-11 shrink-0 items-center rounded-xl px-3 font-semibold ${isActive ? 'bg-brand text-cream' : 'hover:bg-white'}`}>
              {t(`admin.${s}`)}
            </NavLink>
          ))}
        </nav>
        <div className="min-w-0">
          <Routes>
            <Route index element={<Navigate to="venues" replace />} />
            <Route path="venues" element={<VenuesSection />} />
            <Route path="users" element={<UsersSection />} />
            <Route path="halls" element={<HallsSection />} />
            <Route path="halls/:id/layout" element={<LayoutEditor />} />
            <Route path="zones" element={<ZonesSection />} />
            <Route path="tables" element={<TablesSection />} />
            <Route path="assignments" element={<AssignmentsSection />} />
            <Route path="orders" element={<OrdersSection />} />
            <Route path="analytics" element={<AnalyticsSection />} />
            <Route path="reviews" element={<AdminReviewsSection />} />
          </Routes>
        </div>
      </div>
    </StaffShell>
  )
}

const yesNo = (t: (k: string) => string, v: boolean) => (v ? t('admin.yes') : t('admin.no'))

function VenuesSection() {
  const { t } = useTranslation()
  const l = useLocalized()
  return (
    <AdminCrud<Schemas['Venue'], Schemas['VenueRequest']>
      title={t('admin.venues')}
      path="/api/admin/venues"
      columns={[
        { header: t('admin.name'), cell: (v) => l(v.name) },
        { header: t('admin.slug'), cell: (v) => v.slug },
        { header: t('admin.sortOrder'), cell: (v) => v.sortOrder },
        { header: t('admin.paused'), cell: (v) => yesNo(t, v.isPaused) },
      ]}
      empty={{ slug: '', name: { kg: '', ru: '' }, isPaused: false, sortOrder: 0 }}
      toRequest={(v) => ({ slug: v.slug, name: v.name, description: v.description, logoUrl: v.logoUrl, coverUrl: v.coverUrl, isPaused: v.isPaused, sortOrder: v.sortOrder })}
      form={(v, set) => (
        <>
          <TextField label={t('admin.slug')} value={v.slug} onChange={(slug) => set({ slug })} required pattern="[a-z0-9-]+" />
          <TextField label={t('admin.sortOrder')} type="number" value={v.sortOrder} onChange={(s) => set({ sortOrder: Number(s) })} required />
          <TextField label={t('admin.nameKg')} value={v.name.kg} onChange={(kg) => set({ name: { ...v.name, kg } })} required />
          <TextField label={t('admin.nameRu')} value={v.name.ru} onChange={(ru) => set({ name: { ...v.name, ru } })} required />
          <CheckField label={t('admin.paused')} checked={v.isPaused} onChange={(isPaused) => set({ isPaused })} />
        </>
      )}
    />
  )
}

function HallsSection() {
  const { t } = useTranslation()
  const l = useLocalized()
  return (
    <AdminCrud<Schemas['Hall'], Schemas['HallRequest']>
      title={t('admin.halls')}
      path="/api/admin/halls"
      rowActions={(h) => <NavLink className="btn btn-secondary" to={`/admin/halls/${h.id}/layout`}>{t('layout.title')}</NavLink>}
      columns={[
        { header: t('admin.name'), cell: (h) => l(h.name) },
        { header: t('admin.floor'), cell: (h) => h.floor },
        { header: t('admin.bookable'), cell: (h) => yesNo(t, h.bookable) },
      ]}
      empty={{ name: { kg: '', ru: '' }, floor: 1, bookable: true }}
      toRequest={(h) => ({ name: h.name, floor: h.floor, bookable: h.bookable })}
      form={(h, set) => (
        <>
          <TextField label={t('admin.nameKg')} value={h.name.kg} onChange={(kg) => set({ name: { ...h.name, kg } })} required />
          <TextField label={t('admin.nameRu')} value={h.name.ru} onChange={(ru) => set({ name: { ...h.name, ru } })} required />
          <TextField label={t('admin.floor')} type="number" value={h.floor} onChange={(s) => set({ floor: Number(s) })} required />
          <CheckField label={t('admin.bookable')} checked={h.bookable} onChange={(bookable) => set({ bookable })} />
        </>
      )}
    />
  )
}

/** Зона брони (AT-10): бронируется целиком; столы входят в зону через поле «Зона» стола. */
function ZonesSection() {
  const { t } = useTranslation()
  const l = useLocalized()
  const halls = useAdminList<Schemas['Hall']>('/api/admin/halls')
  const tables = useAdminList<Schemas['Table']>('/api/admin/tables')
  return (
    <>
      <AdminCrud<Schemas['Zone'], Schemas['ZoneRequest']>
        title={t('admin.zones')}
        path="/api/admin/zones"
        columns={[
          { header: t('admin.name'), cell: (z) => <span className="font-semibold">{l(z.name)}</span> },
          { header: t('admin.hall'), cell: (z) => l(halls.find((h) => h.id === z.hallId)?.name) || `#${z.hallId}` },
          { header: t('admin.capacity'), cell: (z) => z.capacity },
          { header: t('admin.tables'), cell: (z) => z.tableIds.map((id) => tables.find((x) => x.id === id)?.number ?? `#${id}`).join(', ') || '—' },
        ]}
        empty={{ hallId: 0, name: { kg: '', ru: '' }, capacity: 10 }}
        toRequest={(z) => ({ hallId: z.hallId, name: z.name, capacity: z.capacity })}
        form={(z, set) => (
          <>
            <SelectField label={t('admin.hall')} value={z.hallId || ''} onChange={(s) => set({ hallId: Number(s) })} required>
              <option value="">{t('admin.choose')}</option>
              {halls.map((h) => <option key={h.id} value={h.id}>{l(h.name)}</option>)}
            </SelectField>
            <TextField label={t('admin.capacity')} type="number" min={1} value={z.capacity} onChange={(s) => set({ capacity: Number(s) })} required />
            <TextField label={t('admin.nameKg')} value={z.name.kg} onChange={(kg) => set({ name: { ...z.name, kg } })} required />
            <TextField label={t('admin.nameRu')} value={z.name.ru} onChange={(ru) => set({ name: { ...z.name, ru } })} required />
          </>
        )}
      />
      <p className="mt-3 text-sm text-muted">{t('admin.zonesRules')}</p>
    </>
  )
}

function TablesSection() {
  const { t } = useTranslation()
  const l = useLocalized()
  const halls = useAdminList<Schemas['Hall']>('/api/admin/halls')
  const zones = useAdminList<Schemas['Zone']>('/api/admin/zones')
  const [hallId, setHallId] = useState('')
  const [qr, setQr] = useState<Schemas['Table'] | null>(null)
  const hallName = (id: number) => l(halls.find((h) => h.id === id)?.name) || `#${id}`
  return (
    <>
      <AdminCrud<Schemas['Table'], Schemas['TableRequest']>
        title={t('admin.tables')}
        path="/api/admin/tables"
        listQuery={hallId ? `?hallId=${hallId}` : ''}
        filters={
          <>
            <SelectField label={t('admin.hall')} value={hallId} onChange={setHallId}>
              <option value="">{t('admin.allHalls')}</option>
              {halls.map((h) => <option key={h.id} value={h.id}>{l(h.name)}</option>)}
            </SelectField>
            <QrPdfButton hallId={hallId} />
          </>
        }
        columns={[
          {
            header: t('admin.number'),
            cell: (x) => (
              <span className="font-semibold">
                {x.number}
                {/* ТЗ v1.0 §6.8: реальной планировки нет — демо-стол помечен текстом, а не только цветом */}
                {x.demo && <span className="ml-2 rounded border border-muted/50 px-1.5 text-xs font-medium text-muted">DEMO</span>}
              </span>
            ),
          },
          { header: t('admin.hall'), cell: (x) => hallName(x.hallId) },
          { header: t('admin.capacity'), cell: (x) => x.capacity },
          { header: t('admin.seatType'), cell: (x) => (x.seatType ? t(`admin.seatTypes.${x.seatType}`) : '—') },
          { header: t('admin.bookable'), cell: (x) => yesNo(t, x.bookable) },
          { header: t('admin.zone'), cell: (x) => l(zones.find((z) => z.id === x.zoneId)?.name) || '—' },
          { header: t('admin.active'), cell: (x) => yesNo(t, x.active) },
        ]}
        empty={{ hallId: Number(hallId) || 0, number: '', capacity: 4, bookable: true, active: true, demo: false }}
        toRequest={(x) => ({
          hallId: x.hallId, number: x.number, capacity: x.capacity, bookable: x.bookable, zoneId: x.zoneId, active: x.active,
          // координаты плана правит редактор планировки (R9); форма переносит их как есть — PUT заменяет запись целиком
          seatType: x.seatType, shape: x.shape, x: x.x, y: x.y, rotation: x.rotation, width: x.width, height: x.height, demo: x.demo,
        })}
        form={(x, set) => (
          <>
            <SelectField label={t('admin.hall')} value={x.hallId || ''} onChange={(s) => set({ hallId: Number(s), zoneId: null })} required>
              <option value="">{t('admin.choose')}</option>
              {halls.map((h) => <option key={h.id} value={h.id}>{l(h.name)}</option>)}
            </SelectField>
            <TextField label={t('admin.number')} value={x.number} onChange={(number) => set({ number })} required placeholder="1-07" />
            <TextField label={t('admin.capacity')} type="number" min={1} value={x.capacity} onChange={(s) => set({ capacity: Number(s) })} required />
            <SelectField label={t('admin.zone')} value={x.zoneId ?? ''} onChange={(s) => set({ zoneId: Number(s) || null })}>
              <option value="">{t('admin.noZone')}</option>
              {zones.filter((z) => z.hallId === x.hallId).map((z) => <option key={z.id} value={z.id}>{l(z.name)}</option>)}
            </SelectField>
            <CheckField label={t('admin.bookable')} checked={x.bookable} onChange={(bookable) => set({ bookable })} />
            <CheckField label={t('admin.active')} checked={x.active ?? true} onChange={(active) => set({ active })} />
            <SelectField label={t('admin.seatType')} value={x.seatType ?? ''} onChange={(s) => set({ seatType: (s || null) as Schemas['TableRequest']['seatType'] })}>
              <option value="">{t('admin.seatTypeNone')}</option>
              {SEAT_TYPES.map((st) => <option key={st} value={st}>{t(`admin.seatTypes.${st}`)}</option>)}
            </SelectField>
            <CheckField label={t('admin.demo')} checked={x.demo ?? false} onChange={(demo) => set({ demo })} />
          </>
        )}
        rowActions={(x) => <button type="button" onClick={() => setQr(x)} className="btn btn-secondary">{t('admin.qr')}</button>}
      />
      {qr && <QrDialog table={qr} onClose={() => setQr(null)} />}
    </>
  )
}

type UserForm = Omit<Schemas['UserRequest'], 'password' | 'email'> & { password: string; email: string }

function UsersSection() {
  const { t } = useTranslation()
  const l = useLocalized()
  const { sub } = useClaims()
  const venues = useAdminList<Schemas['Venue']>('/api/admin/venues')
  const halls = useAdminList<Schemas['Hall']>('/api/admin/halls')
  const [role, setRole] = useState('')
  const isSelf = (u: Schemas['User']) => String(u.id) === sub
  return (
    <>
      <AdminCrud<Schemas['User'], UserForm>
        title={t('admin.users')}
        path="/api/admin/users"
        listQuery={role ? `?role=${role}` : ''}
        filters={
          <SelectField label={t('admin.role')} value={role} onChange={setRole}>
            <option value="">{t('admin.allRoles')}</option>
            {ROLES.map((r) => <option key={r} value={r}>{t(`role.${r}`)}</option>)}
          </SelectField>
        }
        columns={[
          { header: t('admin.name'), cell: (u) => <>{u.name}{isSelf(u) && <span className="ml-2 rounded-full bg-peach px-2 text-sm">{t('admin.you')}</span>}</> },
          { header: t('login.phone'), cell: (u) => u.phone },
          { header: t('admin.role'), cell: (u) => t(`role.${u.role}`) },
          { header: `${t('admin.venue')} / ${t('admin.hall')}`, cell: (u) => (u.venueId ? l(venues.find((v) => v.id === u.venueId)?.name) : u.hallId ? l(halls.find((h) => h.id === u.hallId)?.name) : '—') },
          { header: t('admin.active'), cell: (u) => yesNo(t, u.active) },
        ]}
        empty={{ name: '', phone: '+996', email: '', password: '', role: 'COOK', venueId: null, hallId: null, active: true, lang: 'ru' }}
        toRequest={(u) => ({ name: u.name, phone: u.phone, email: u.email ?? '', password: '', role: u.role, venueId: u.venueId ?? null, hallId: u.hallId ?? null, active: u.active, lang: u.lang })}
        // пустой пароль при изменении — «не менять» (AT-02b), пустой email — null
        beforeSave={(u) => ({ ...u, password: u.password || null, email: u.email.trim() || null })}
        canDelete={(u) => !isSelf(u)}
        form={(u, set, isNew) => (
          <>
            <TextField label={t('admin.name')} value={u.name} onChange={(name) => set({ name })} required maxLength={100} />
            <TextField label={t('login.phone')} type="tel" value={u.phone} onChange={(phone) => set({ phone: phone.replace(/[^\d+]/g, '') })} required pattern="\+996\d{9}" />
            <TextField label={t('admin.email')} type="email" value={u.email} onChange={(email) => set({ email })} />
            <TextField label={t('admin.password')} type="password" autoComplete="new-password" value={u.password} onChange={(password) => set({ password })} required={isNew} placeholder={isNew ? '' : t('admin.passwordKeep')} />
            <SelectField label={t('admin.role')} value={u.role} onChange={(r) => set({ role: r as UserForm['role'], venueId: null, hallId: null })} required>
              {ROLES.map((r) => <option key={r} value={r}>{t(`role.${r}`)}</option>)}
            </SelectField>
            {(u.role === 'COOK' || u.role === 'VENUE_MANAGER') && (
              <SelectField label={t('admin.venue')} value={u.venueId ?? ''} onChange={(s) => set({ venueId: Number(s) || null })} required>
                <option value="">{t('admin.choose')}</option>
                {venues.map((v) => <option key={v.id} value={v.id}>{l(v.name)}</option>)}
              </SelectField>
            )}
            {(u.role === 'WAITER' || u.role === 'FLOOR_ADMIN') && (
              <SelectField label={t('admin.hall')} value={u.hallId ?? ''} onChange={(s) => set({ hallId: Number(s) || null })} required>
                <option value="">{t('admin.choose')}</option>
                {halls.map((h) => <option key={h.id} value={h.id}>{l(h.name)}</option>)}
              </SelectField>
            )}
            <SelectField label={t('admin.lang')} value={u.lang ?? 'ru'} onChange={(lang) => set({ lang: lang as UserForm['lang'] })}>
              <option value="kg">Кыргызча</option>
              <option value="ru">Русский</option>
            </SelectField>
            <CheckField label={t('admin.active')} checked={!!u.active} onChange={(active) => set({ active })} />
          </>
        )}
      />
      <p className="mt-3 text-sm text-muted">{t('admin.rules')}</p>
    </>
  )
}
