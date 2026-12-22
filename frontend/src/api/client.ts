import type { components } from './core'
import { useAuth } from '../stores/auth'
import i18n from '../i18n'

export type Schemas = components['schemas']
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

/**
 * Один вызов API. Префикс /core или /order срезают Vite-proxy и nginx.
 * Токен берётся из стора; язык ответа — по выбранному языку интерфейса.
 */
export async function api<T>(service: Service, path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers)
  headers.set('Accept-Language', i18n.language)
  if (init.body && !headers.has('Content-Type')) headers.set('Content-Type', 'application/json')
  const token = useAuth.getState().accessToken
  if (token) headers.set('Authorization', `Bearer ${token}`)

  const response = await fetch(`/${service}${path}`, { ...init, headers })
  if (!response.ok) {
    throw new ApiError(await readProblem(response))
  }
  return (response.status === 204 ? undefined : await response.json()) as T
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
