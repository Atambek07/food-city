import type { components } from './core'
import type { components as orderComponents } from './order'
import { useAuth } from '../stores/auth'
import { decodeJwt, expiresSoon } from '../auth/jwt'
import i18n from '../i18n'

export type Schemas = components['schemas']
/** Схемы order-service (`src/api/order.d.ts` из docs/openapi/order.yaml). */
export type OrderSchemas = orderComponents['schemas']
export type ProblemDetail = Schemas['ProblemDetail']

/** Ошибка API в формате ProblemDetail (RFC 9457): экран показывает detail или title. */
export class ApiError extends Error {
  readonly status: number
  readonly problem: ProblemDetail

  constructor(problem: ProblemDetail) {
    super(problem.detail ?? problem.title)
    this.status = problem.status
    this.problem = problem
  }
}

type Service = 'core' | 'order'
/** `auth: false` — публичный вызов (табло): без Authorization и без refresh. */
export type ApiInit = RequestInit & { auth?: boolean }

/**
 * Один вызов API. Префикс /core или /order срезают Vite-proxy и nginx.
 * Токен берётся из стора; язык ответа — по выбранному языку интерфейса.
 */
export async function api<T>(service: Service, path: string, init: ApiInit = {}): Promise<T> {
  const response = await request(service, path, init)
  return (response.status === 204 ? undefined : await response.json()) as T
}

/** То же, что {@link api}, но тело — файл (PDF с QR столов). */
export async function apiBlob(service: Service, path: string, init: ApiInit = {}): Promise<Blob> {
  return (await request(service, path, init)).blob()
}

/**
 * Сохранить файл в браузере. Ссылка вставляется в документ (Firefox не скачивает по отдельной ссылке),
 * адрес отзывается не сразу — иначе загрузка может оборваться.
 */
export function saveBlob(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  setTimeout(() => URL.revokeObjectURL(url), 10_000)
}

async function request(service: Service, path: string, { auth = true, ...init }: ApiInit): Promise<Response> {
  const headers = new Headers(init.headers)
  headers.set('Accept-Language', i18n.language)
  // FormData (загрузка фото) — Content-Type с границей ставит сам браузер
  if (init.body && !(init.body instanceof FormData) && !headers.has('Content-Type')) headers.set('Content-Type', 'application/json')
  const token = auth && !path.startsWith('/api/auth/') ? await ensureFreshToken() : null
  if (token) headers.set('Authorization', `Bearer ${token}`)

  let response = await fetch(`/${service}${path}`, { ...init, headers })
  // часы устройства отстают (планшет кухни): по ним access ещё жив, а сервер уже отказал — один refresh и повтор
  if (response.status === 401 && token) {
    const fresh = await refreshOnce()
    if (fresh && fresh !== token) {
      headers.set('Authorization', `Bearer ${fresh}`)
      response = await fetch(`/${service}${path}`, { ...init, headers })
    }
  }
  if (!response.ok) {
    throw new ApiError(await readProblem(response))
  }
  return response
}

async function readProblem(response: Response): Promise<ProblemDetail> {
  try {
    const body = (await response.json()) as Partial<ProblemDetail>
    if (body && typeof body.title === 'string') return { ...body, status: response.status } as ProblemDetail
  } catch {
    // тело не JSON (например, 502 от прокси) — ниже общий текст
  }
  return { type: 'about:blank', title: response.statusText || 'Ошибка сети', status: response.status }
}

let refreshing: Promise<string | null> | null = null

/**
 * Access живёт 15 мин (ТЗ §14): за минуту до конца берём новый по refresh. Параллельные вызовы ждут один запрос.
 * Refresh отклонён (400/401/403: истёк, сотрудник отключён) — выходим, экран персонала отправит на вход.
 * 5xx, 429, сеть — оставляем старый токен, попробуем при следующем вызове.
 */
export function ensureFreshToken(): Promise<string | null> {
  const { accessToken, refreshToken } = useAuth.getState()
  const claims = decodeJwt(accessToken)
  if (!claims || !expiresSoon(claims) || !refreshToken) return Promise.resolve(accessToken)
  return refreshOnce()
}

/** Один refresh на все параллельные вызовы. */
function refreshOnce(): Promise<string | null> {
  if (!useAuth.getState().refreshToken) return Promise.resolve(null)
  refreshing ??= refresh().finally(() => {
    refreshing = null
  })
  return refreshing
}

async function refresh(): Promise<string | null> {
  // refresh читаем прямо перед запросом: другая вкладка могла его уже сменить (storage → rehydrate)
  const sent = useAuth.getState().refreshToken
  // за время запроса пользователь вышел или другая вкладка обновила пару — ответ не записываем
  const changed = () => useAuth.getState().refreshToken !== sent
  try {
    const response = await fetch('/core/api/auth/refresh', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken: sent }),
    })
    if (changed()) return useAuth.getState().accessToken
    if (response.status === 400 || response.status === 401 || response.status === 403) {
      useAuth.getState().logout()
      return null
    }
    if (!response.ok) return useAuth.getState().accessToken
    const tokens = (await response.json()) as Schemas['TokenResponse']
    if (changed()) return useAuth.getState().accessToken
    useAuth.getState().setTokens(tokens.accessToken, tokens.refreshToken)
    return tokens.accessToken
  } catch (e) {
    console.warn('refresh не удался, повторим позже', e)
    return useAuth.getState().accessToken
  }
}
