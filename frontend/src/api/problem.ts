import type { TFunction } from 'i18next'
import { ApiError } from './client'

const STATUS_KEYS: Record<number, string> = {
  400: 'validation',
  401: 'unauthorized',
  403: 'forbidden',
  404: 'notFound',
  409: 'conflict',
  413: 'tooLarge',
  429: 'tooMany',
  503: 'unavailable',
}

/**
 * Ошибка запроса → понятный гостю текст (ТЗ §15, ProblemDetail RFC 9457).
 * `detail` сервер пишет по-человечески на языке запроса: клиент шлёт Accept-Language, перевод на KG — словарь
 * ErrorTexts в core и order (AT-01a). Без detail — ошибки полей, иначе общий текст по статусу. Нет сети — свой текст.
 */
export function problemText(error: unknown, t: TFunction): string {
  if (error instanceof ApiError) {
    const { status, detail, errors } = error.problem
    const generic = t(`problem.${STATUS_KEYS[status] ?? (status >= 500 ? 'server' : 'unknown')}`)
    if (detail) return detail
    if (errors?.length) return errors.map((e) => e.message).join('. ')
    return generic
  }
  // fetch без ответа (нет сети, DNS) бросает TypeError
  if (error instanceof TypeError) return t('problem.network')
  return t('problem.unknown')
}
