import { useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, ApiError, type Schemas } from '../../api/client'
import { problemText } from '../../api/problem'
import { safeNext } from '../../auth/safeNext'
import { PhoneField } from '../../components/PhoneField'
import { useAuth } from '../../stores/auth'

/** Вход клиента `/login` (дизайн V2-Login): телефон + пароль, одна ошибка на оба поля, после входа — `?next=` или кабинет. */
export function LoginPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const next = useSearchParams()[0].get('next')
  const setTokens = useAuth((s) => s.setTokens)
  const [phone, setPhone] = useState('+996')
  const [password, setPassword] = useState('')
  const login = useMutation({
    mutationFn: () => api<Schemas['TokenResponse']>('core', '/api/auth/login', { method: 'POST', body: JSON.stringify({ phone, password }) }),
    onSuccess: (tokens) => {
      setTokens(tokens.accessToken, tokens.refreshToken)
      navigate(safeNext(next) ?? '/me', { replace: true })
    },
  })
  const wrong = login.error instanceof ApiError && (login.error.status === 401 || login.error.status === 400)

  return (
    <main className="mx-auto grid max-w-md gap-4 p-6">
      <div>
        <h1 className="text-3xl font-extrabold tracking-tight">{t('account.loginTitle')}</h1>
        <p className="mt-1 text-muted">{t('account.loginWhy')}</p>
      </div>
      <form
        className="grid gap-4"
        onSubmit={(e) => {
          e.preventDefault()
          login.mutate()
        }}
      >
        <PhoneField value={phone} onChange={setPhone} />
        <label className="block font-medium">{t('form.password')}
          <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required autoComplete="current-password" className="field mt-1" />
        </label>
        {login.error && <p role="alert" className="rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{wrong ? t('login.invalid') : problemText(login.error, t)}</p>}
        <button type="submit" disabled={login.isPending} className="btn btn-primary min-h-14 text-lg">{login.isPending ? t('login.pending') : t('login.submit')}</button>
      </form>
      <Link to={next ? `/register?next=${encodeURIComponent(next)}` : '/register'} className="btn btn-secondary">{t('account.createAccount')}</Link>
      <p className="text-sm text-muted">{t('account.noLoginNeeded')}</p>
    </main>
  )
}
