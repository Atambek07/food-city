import { useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type Schemas } from '../../api/client'
import { problemText } from '../../api/problem'
import { safeNext } from '../../auth/safeNext'
import { PhoneField } from '../../components/PhoneField'
import { useAuth } from '../../stores/auth'

/** Регистрация клиента `/register` (дизайн V2-Login ⑤, V2-Consent): имя, телефон, пароль от 8, обязательное согласие; после — сразу вход. */
export function RegisterPage() {
  const { t, i18n } = useTranslation()
  const navigate = useNavigate()
  const next = useSearchParams()[0].get('next')
  const setTokens = useAuth((s) => s.setTokens)
  const [form, setForm] = useState({ name: '', phone: '+996', email: '', password: '', consent: false })
  const set = (patch: Partial<typeof form>) => setForm((f) => ({ ...f, ...patch }))
  const register = useMutation({
    mutationFn: () => {
      const body: Schemas['RegisterRequest'] = {
        name: form.name.trim(),
        phone: form.phone,
        email: form.email.trim() || null,
        password: form.password,
        lang: i18n.language === 'kg' ? 'kg' : 'ru',
      }
      return api<Schemas['TokenResponse']>('core', '/api/auth/register', { method: 'POST', body: JSON.stringify(body) })
    },
    onSuccess: (tokens) => {
      setTokens(tokens.accessToken, tokens.refreshToken)
      navigate(safeNext(next) ?? '/me', { replace: true })
    },
  })

  return (
    <main className="mx-auto grid max-w-md gap-4 p-6">
      <h1 className="text-3xl font-extrabold tracking-tight">{t('account.registerTitle')}</h1>
      <form
        className="grid gap-4"
        onSubmit={(e) => {
          e.preventDefault()
          if (form.consent) register.mutate()
        }}
      >
        <label className="block font-medium">{t('form.name')}
          <input value={form.name} onChange={(e) => set({ name: e.target.value })} required maxLength={100} autoComplete="name" className="field mt-1" />
        </label>
        <PhoneField value={form.phone} onChange={(phone) => set({ phone })} />
        <label className="block font-medium">{t('account.email')}
          <input type="email" value={form.email} onChange={(e) => set({ email: e.target.value })} autoComplete="email" className="field mt-1" />
        </label>
        <label className="block font-medium">{t('form.password')}
          <input type="password" value={form.password} onChange={(e) => set({ password: e.target.value })} required minLength={8} maxLength={72} autoComplete="new-password" aria-describedby="password-hint" className="field mt-1" />
          <span id="password-hint" className="mt-1 block text-sm font-normal text-muted">{t('account.passwordHint')}</span>
        </label>
        <div className="grid gap-1">
          <label className="flex min-h-11 items-start gap-3 font-medium">
            <input type="checkbox" checked={form.consent} onChange={(e) => set({ consent: e.target.checked })} required className="mt-1 h-6 w-6 shrink-0 accent-brand" />
            <span>{t('consent.label')} <span className="text-sm font-normal text-muted">{t('consent.lawyer')}</span></span>
          </label>
          <Link to="/privacy" className="ml-9 inline-flex min-h-11 items-center font-semibold text-brand underline">{t('consent.policy')}</Link>
        </div>
        {register.error && <p role="alert" className="rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(register.error, t)}</p>}
        <button type="submit" disabled={!form.consent || register.isPending} className="btn btn-primary min-h-14 text-lg">{register.isPending ? t('account.registering') : t('account.register')}</button>
      </form>
      <Link to={next ? `/login?next=${encodeURIComponent(next)}` : '/login'} className="inline-flex min-h-11 items-center justify-center font-semibold text-brand underline">{t('account.haveAccount')}</Link>
    </main>
  )
}
