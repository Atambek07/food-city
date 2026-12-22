import { useTranslation } from 'react-i18next'
import { ApiError } from '../api/client'

/** Загрузка и ошибка запроса — одинаково на всех экранах. */
export function QueryState({ isLoading, error, onRetry }: { isLoading: boolean; error: unknown; onRetry: () => void }) {
  const { t } = useTranslation()
  if (isLoading) return <p className="p-4 text-muted" role="status">{t('app.loading')}</p>
  if (!error) return null
  return (
    <div className="p-4" role="alert">
      <p>{error instanceof ApiError ? error.message : t('app.error')}</p>
      <button type="button" onClick={onRetry} className="mt-2 rounded bg-brand px-3 py-1 text-cream">{t('app.retry')}</button>
    </div>
  )
}
