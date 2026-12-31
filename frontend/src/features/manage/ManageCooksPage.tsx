import { NavLink } from 'react-router'
import { useTranslation } from 'react-i18next'
import type { Schemas } from '../../api/client'
import { useClaims } from '../../auth/RequireRole'
import { AdminCrud } from '../admin/AdminCrud'
import { CheckField, SelectField, TextField } from '../admin/Fields'
import { StaffShell } from '../staff/StaffShell'

const tab = ({ isActive }: { isActive: boolean }) => `btn ${isActive ? 'bg-peach text-brand-dark' : 'text-cream'}`

/** Вкладки менеджера точки «Кухня | Меню | Стоп-лист | Повара | Отзывы» (у повара их нет — у него кухня и стоп-лист). */
export function ManagerTabs() {
  const { t } = useTranslation()
  const { role } = useClaims()
  if (role !== 'VENUE_MANAGER') return null
  return (
    <nav aria-label={t('manage.sections')} className="flex flex-wrap gap-1">
      <NavLink to="/kitchen" className={tab}>{t('manage.kitchen')}</NavLink>
      <NavLink to="/manage/menu" className={tab}>{t('manage.menu')}</NavLink>
      <NavLink to="/stop-list" className={tab}>{t('manage.stopList')}</NavLink>
      <NavLink to="/manage/hours" className={tab}>{t('manage.hours')}</NavLink>
      <NavLink to="/manage/cooks" className={tab}>{t('manage.cooks')}</NavLink>
      <NavLink to="/manage/orders" className={tab}>{t('manage.orders')}</NavLink>
      <NavLink to="/manage/report" className={tab}>{t('manage.report')}</NavLink>
      <NavLink to="/manage/reviews" className={tab}>{t('reviews.title')}</NavLink>
    </nav>
  )
}

type CookForm = Omit<Schemas['CookRequest'], 'password' | 'email'> & { password: string; email: string }

/**
 * Повара своей точки /manage/cooks (ТЗ §4 «повара точки», AT-13c). Роль и точку ставит сервер из токена.
 * Удаления нет: повара отключают (active=false), отключённый не может войти.
 */
export function ManageCooksPage() {
  const { t } = useTranslation()
  return (
    <StaffShell title={t('manage.cooks')} actions={<ManagerTabs />}>
      <div className="p-4 lg:p-8">
        <AdminCrud<Schemas['User'], CookForm>
          title={t('manage.cooks')}
          path="/api/manage/cooks"
          columns={[
            { header: t('admin.name'), cell: (u) => u.name },
            { header: t('login.phone'), cell: (u) => u.phone },
            { header: t('admin.active'), cell: (u) => (u.active ? t('admin.yes') : t('admin.no')) },
          ]}
          empty={{ name: '', phone: '+996', email: '', password: '', active: true, lang: 'ru' }}
          toRequest={(u) => ({ name: u.name, phone: u.phone, email: u.email ?? '', password: '', active: u.active, lang: u.lang })}
          // пустой пароль при изменении — «не менять», пустой email — null (как в админке)
          beforeSave={(u) => ({ ...u, password: u.password || null, email: u.email.trim() || null })}
          canDelete={() => false}
          form={(u, set, isNew) => (
            <>
              <TextField label={t('admin.name')} value={u.name} onChange={(name) => set({ name })} required maxLength={100} />
              <TextField label={t('login.phone')} type="tel" value={u.phone} onChange={(phone) => set({ phone: phone.replace(/[^\d+]/g, '') })} required pattern="\+996\d{9}" />
              <TextField label={t('admin.email')} type="email" value={u.email} onChange={(email) => set({ email })} />
              <TextField label={t('admin.password')} type="password" autoComplete="new-password" value={u.password} onChange={(password) => set({ password })} required={isNew} minLength={8} placeholder={isNew ? '' : t('admin.passwordKeep')} />
              <SelectField label={t('admin.lang')} value={u.lang ?? 'ru'} onChange={(lang) => set({ lang: lang as CookForm['lang'] })}>
                <option value="kg">Кыргызча</option>
                <option value="ru">Русский</option>
              </SelectField>
              <CheckField label={t('admin.active')} checked={!!u.active} onChange={(active) => set({ active })} />
            </>
          )}
        />
        <p className="mt-3 text-sm text-muted">{t('manage.cooksRules')}</p>
      </div>
    </StaffShell>
  )
}
