import { useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { Navigate, useSearchParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, ApiError, type Schemas } from '../../api/client'
import { decodeJwt } from '../../auth/jwt'
import { safeNext } from '../../auth/safeNext'
import { LangSwitch } from '../../components/LangSwitch'
import { useAuth } from '../../stores/auth'
import { nextForRole, ROLE_HOME } from './roles'
import { problemText } from '../../api/problem'

/** Вход персонала по телефону и паролю (POST /api/auth/login). После входа — `next` или экран роли. */
export function StaffLoginPage() {
  const { t } = useTranslation()
  const [params] = useSearchParams()
  const token = useAuth((s) => s.accessToken)
  const setTokens = useAuth((s) => s.setTokens)
  const [phone, setPhone] = useState('+996')
  const [password, setPassword] = useState('')
  const login = useMutation({
    mutationFn: () => api<Schemas['TokenResponse']>('core', '/api/auth/login', { method: 'POST', body: JSON.stringify({ phone, password }) }),
    onSuccess: (tokens) => setTokens(tokens.accessToken, tokens.refreshToken),
  })

  const role = decodeJwt(token)?.role
  if (role) {
    // только свой путь: защита от открытого редиректа и зацикливания на входе
    return <Navigate to={nextForRole(safeNext(params.get('next')), role) ?? ROLE_HOME[role] ?? '/'} replace />
  }

  const error = login.error
  return (
    <main className="mx-auto flex min-h-dvh max-w-sm flex-col justify-center p-4">
      <div className="mb-6 flex items-center justify-between">
        <h1 className="text-2xl font-semibold">{t('login.title')}</h1>
        <div className="rounded-xl bg-brand p-1"><LangSwitch /></div>
      </div>
      <form
        onSubmit={(e) => {
          e.preventDefault()
          login.mutate()
        }}
        className="grid gap-4"
      >
        <label className="font-medium">
          {t('login.phone')}
          <input type="tel" autoComplete="username" value={phone} onChange={(e) => setPhone(e.target.value.replace(/[^\d+]/g, ''))} pattern="\+996\d{9}" required className="field mt-1" />
        </label>
        <label className="font-medium">
          {t('login.password')}
          <input type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} required className="field mt-1" />
        </label>
        {error && (
          <p role="alert" className="rounded-xl bg-st-cancel p-3 text-st-cancel-ink">
            {error instanceof ApiError && error.status === 401 ? t('login.invalid') : problemText(error, t)}
          </p>
        )}
        <button type="submit" disabled={login.isPending} className="btn btn-primary min-h-13">
          {login.isPending ? t('login.pending') : t('login.submit')}
        </button>
      </form>
    </main>
  )
}
