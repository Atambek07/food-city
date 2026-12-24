import { afterEach, describe, expect, it, vi } from 'vitest'
import { act, renderHook } from '@testing-library/react'
import { useAuth } from '../stores/auth'
import { useStomp } from './useStomp'

const stomp = vi.hoisted(() => ({ config: null as null | Record<string, any>, client: null as null | Record<string, any> }))
vi.mock('@stomp/stompjs', () => ({
  Client: vi.fn(function (this: Record<string, any>, config: Record<string, any>) {
    stomp.config = config
    this.subscribe = vi.fn()
    this.activate = vi.fn()
    this.deactivate = vi.fn()
    stomp.client = this
  }),
}))

describe('useStomp', () => {
  afterEach(() => useAuth.getState().logout())

  it('подписывается при подключении и зовёт onConnect (ресинк после разрыва)', async () => {
    const onConnect = vi.fn()
    const onMessage = vi.fn()
    const { unmount } = renderHook(() => useStomp('/topic/cashier', onMessage, { onConnect }))
    expect(stomp.client!.activate).toHaveBeenCalled()
    stomp.config!.onConnect()
    stomp.config!.onConnect() // переподключение
    expect(stomp.client!.subscribe).toHaveBeenCalledWith('/topic/cashier', expect.any(Function), {})
    expect(onConnect).toHaveBeenCalledTimes(2)
    stomp.client!.subscribe.mock.calls[0][1]({ body: '{"id":1}' })
    expect(onMessage).toHaveBeenCalledWith({ id: 1 })
    unmount()
    expect(stomp.client!.deactivate).toHaveBeenCalled()
  })

  it('публичный топик — CONNECT без JWT', async () => {
    useAuth.getState().setTokens('a.b.c', 'r')
    renderHook(() => useStomp('/topic/board', vi.fn(), { auth: false }))
    await stomp.config!.beforeConnect()
    expect(stomp.client!.connectHeaders).toEqual({})
  })

  it('заголовки SUBSCRIBE (токен заказа для /topic/payments/{id}); тот же объект по значению не переподключает', () => {
    const { rerender } = renderHook(({ token }) => useStomp('/topic/payments/9001', vi.fn(), { auth: false, headers: { token } }), { initialProps: { token: 'tok' } })
    const first = stomp.client
    rerender({ token: 'tok' })
    expect(stomp.client).toBe(first)
    stomp.config!.onConnect()
    expect(stomp.client!.subscribe).toHaveBeenCalledWith('/topic/payments/9001', expect.any(Function), { token: 'tok' })
  })

  it('maxFailures: после 3 обрывов подряд — стоп и failed, reconnect подключает заново; успешное подключение сбрасывает счёт', () => {
    const { result } = renderHook(() => useStomp('/topic/orders/tok', vi.fn(), { auth: false, maxFailures: 3 }))
    const first = stomp.client!
    act(() => {
      stomp.config!.onWebSocketClose()
      stomp.config!.onWebSocketClose()
      stomp.config!.onConnect()
      stomp.config!.onWebSocketClose()
      stomp.config!.onWebSocketClose()
    })
    expect(result.current.failed).toBe(false)
    act(() => stomp.config!.onStompError())
    expect(result.current.failed).toBe(true)
    expect(first.deactivate).toHaveBeenCalled()
    act(() => result.current.reconnect())
    expect(result.current.failed).toBe(false)
    expect(stomp.client).not.toBe(first)
    expect(stomp.client!.activate).toHaveBeenCalled()
  })
})
