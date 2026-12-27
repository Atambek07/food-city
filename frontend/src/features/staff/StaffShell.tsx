import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { LangSwitch } from '../../components/LangSwitch'
import { useAuth } from '../../stores/auth'

/** Шапка экранов персонала: название экрана, доп. элементы, язык, выход. `night` — тёмная тема кухни. */
export function StaffShell({ title, night, actions, children }: { title: string; night?: boolean; actions?: ReactNode; children: ReactNode }) {
  const { t } = useTranslation()
  const logout = useAuth((s) => s.logout)
  return (
    <div className={`min-h-dvh ${night ? 'theme-night bg-night text-cream' : 'bg-cream text-ink'}`}>
      <header className="no-print flex flex-wrap items-center gap-3 bg-brand px-4 py-2 text-cream">
        <h1 className="mr-auto text-lg font-semibold">Food City · {title}</h1>
        {actions}
        <LangSwitch />
        <button type="button" onClick={logout} className="btn text-cream/90 underline">{t('staff.logout')}</button>
      </header>
      {children}
    </div>
  )
}
