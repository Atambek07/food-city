import { useEffect, useRef } from 'react'
import { Client } from '@stomp/stompjs'
import { ensureFreshToken } from '../api/client'

export interface StompOptions {
  /** После каждого (пере)подключения: события за время разрыва потеряны — экран перечитывает данные. */
  onConnect?: () => void
  /** false — публичный топик (табло): CONNECT без JWT и без refresh. */
  auth?: boolean
  /** Заголовки SUBSCRIBE: `/topic/payments/{id}` требует `token` = publicToken заказа (AT-03 №13, AT-12b). */
  headers?: Record<string, string>
}

/**
 * Подписка на STOMP-топик order-service (`/order/ws`, docs/architecture.md §5).
 * JWT уходит в CONNECT (решение AT-00 №28), перед каждым (пере)подключением — свежий access.
 * Переподключение — встроенное в stompjs (5 с).
 */
export function useStomp<T>(topic: string | null, onMessage: (payload: T) => void, options: StompOptions = {}): void {
  const handler = useRef(onMessage)
  handler.current = onMessage
  const connected = useRef(options.onConnect)
  connected.current = options.onConnect
  const auth = options.auth ?? true
  // по значению, а не по ссылке: новый объект на каждом рендере не должен переподключать сокет
  const headers = JSON.stringify(options.headers ?? {})

  useEffect(() => {
    if (!topic) return
    const scheme = location.protocol === 'https:' ? 'wss' : 'ws'
    const client = new Client({
      brokerURL: `${scheme}://${location.host}/order/ws`,
      reconnectDelay: 5000,
      beforeConnect: async () => {
        const token = auth ? await ensureFreshToken() : null
        client.connectHeaders = token ? { Authorization: `Bearer ${token}` } : {}
      },
      onConnect: () => {
        client.subscribe(topic, (message) => {
          try {
            handler.current(JSON.parse(message.body) as T)
          } catch (e) {
            console.error('STOMP: не JSON в', topic, e)
          }
        }, JSON.parse(headers) as Record<string, string>)
        connected.current?.()
      },
    })
    client.activate()
    return () => {
      void client.deactivate()
    }
  }, [topic, auth, headers])
}
