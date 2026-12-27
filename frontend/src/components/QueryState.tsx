import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { ApiError } from '../api/client'
import { problemText } from '../api/problem'

/** Загрузка и ошибка запроса — одинаково на всех экранах. */
export function QueryState({ isLoading, error, onRetry, kiosk = false }: { isLoading: boolean; error: unknown; onRetry: () => void; kiosk?: boolean }) {
  const { t } = useTranslation()
  if (isLoading) return <p className="p-4 text-muted" role="status">{t('app.loading')}</p>
  if (!error) return null
  return (
    <div className="p-4" role="alert">
      <p>{problemText(error, t)}</p>
      {!kiosk && error instanceof ApiError && error.status === 404 ? (
        <Link to="/" className="btn btn-secondary mt-3">{t('app.home')}</Link> // повтор 404 ничего не даст
      ) : (
        <button type="button" onClick={onRetry} className="btn btn-primary mt-3">{t('app.retry')}</button>
      )}
    </div>
  )
}
