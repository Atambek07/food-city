import type { ReactNode } from 'react'
import { render } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router'
import { vi } from 'vitest'
import { useAuth } from '../stores/auth'

/** Неподписанный JWT с нужными claims (клиент подпись не проверяет). */
export function fakeJwt(claims: Record<string, unknown>, ttlSec = 900): string {
  const b64 = (o: unknown) => btoa(JSON.stringify(o)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_')
  return `${b64({ alg: 'HS256' })}.${b64({ sub: '7', exp: Math.floor(Date.now() / 1000) + ttlSec, ...claims })}.sig`
}

export function loginAs(claims: Record<string, unknown>): void {
  useAuth.getState().setTokens(fakeJwt(claims), 'refresh')
}

export function renderWithProviders(ui: ReactNode, path = '/') {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[path]}>{ui}</MemoryRouter>
    </QueryClientProvider>,
  )
}

/** fetch-мок по маршрутам: `{'GET /order/api/x': body}`; неизвестный маршрут — 404. Возвращает vi.fn для проверок. */
export function mockFetch(routes: Record<string, unknown>) {
  const fn = vi.fn(async (url: string, init?: RequestInit) => {
    const key = `${init?.method ?? 'GET'} ${url}`
    if (!(key in routes)) return new Response(JSON.stringify({ type: 'about:blank', title: 'нет мока ' + key, status: 404 }), { status: 404 })
    const body = routes[key]
    return body === undefined ? new Response(null, { status: 204 }) : new Response(JSON.stringify(body), { status: 200 })
  })
  vi.stubGlobal('fetch', fn)
  return fn
}

/** Тело запроса из вызова fetch-мока. */
export function bodyOf(fn: ReturnType<typeof mockFetch>, key: string): unknown {
  const call = fn.mock.calls.find(([url, init]) => `${init?.method ?? 'GET'} ${url}` === key)
  return call?.[1]?.body ? JSON.parse(call[1].body as string) : undefined
}
