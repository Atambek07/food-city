import type { TFunction } from 'i18next'
import i18n from '../i18n'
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
 * `detail` сервер пишет по-человечески, но пока только по-русски (перевод по Accept-Language — открытый вопрос AT-01a).
 * Поэтому на кыргызском «не найдено» и сбои сервера — своим текстом по статусу: подробность там гостю ничего не даёт;
 * ошибки данных (400/409/422) оставляем серверными — в них конкретика вроде минимальной суммы.
 * Без detail — ошибки полей, иначе общий текст по статусу. Нет сети — свой текст.
 */
export function problemText(error: unknown, t: TFunction, lang: string = i18n.language): string {
  if (error instanceof ApiError) {
    const { status, detail, errors } = error.problem
    const generic = t(`problem.${STATUS_KEYS[status] ?? (status >= 500 ? 'server' : 'unknown')}`)
    if (lang === 'kg' && (status === 404 || status >= 500)) return generic
    if (detail) return detail
    if (errors?.length) return errors.map((e) => e.message).join('. ')
    return generic
  }
  // fetch без ответа (нет сети, DNS) бросает TypeError
  if (error instanceof TypeError) return t('problem.network')
  return t('problem.unknown')
}
