import { useCallback, useEffect, useRef, useState } from 'react'
import { Client } from '@stomp/stompjs'
import { ensureFreshToken } from '../api/client'

export interface StompOptions {
  /** После каждого (пере)подключения: события за время разрыва потеряны — экран перечитывает данные. */
  onConnect?: () => void
  /** false — публичный топик (табло): CONNECT без JWT и без refresh. */
  auth?: boolean
  /** Заголовки SUBSCRIBE: `/topic/payments/{id}` требует `token` = publicToken заказа (AT-03 №13, AT-12b). */
  headers?: Record<string, string>
  /**
   * Сколько обрывов подряд терпеть, потом сдаться (`failed: true`, экран показывает «обновления не приходят»).
   * Гостю (оплата, статус) — 3; персоналу не задаётся: планшет кухни переподключается бесконечно.
   */
  maxFailures?: number
}

export interface StompState {
  /** Подряд `maxFailures` обрывов — переподключение остановлено. */
  failed: boolean
  /** Попробовать снова (кнопка «Проверить»). */
  reconnect: () => void
}

/**
 * Подписка на STOMP-топик order-service (`/order/ws`, docs/architecture.md §5).
 * JWT уходит в CONNECT (решение AT-00 №28), перед каждым (пере)подключением — свежий access.
 * Переподключение — встроенное в stompjs (5 с).
 */
export function useStomp<T>(topic: string | null, onMessage: (payload: T) => void, options: StompOptions = {}): StompState {
  const handler = useRef(onMessage)
  handler.current = onMessage
  const connected = useRef(options.onConnect)
  connected.current = options.onConnect
  const auth = options.auth ?? true
  // по значению, а не по ссылке: новый объект на каждом рендере не должен переподключать сокет
  const headers = JSON.stringify(options.headers ?? {})
  const maxFailures = options.maxFailures ?? Infinity
  const [failed, setFailed] = useState(false)
  const [generation, setGeneration] = useState(0)

  useEffect(() => {
    if (!topic) return
    let active = true
    let failures = 0
    const fail = () => {
      if (!active || ++failures < maxFailures) return
      active = false
      setFailed(true)
      void client.deactivate()
    }
    const scheme = location.protocol === 'https:' ? 'wss' : 'ws'
    const client = new Client({
      brokerURL: `${scheme}://${location.host}/order/ws`,
      reconnectDelay: 5000,
      beforeConnect: async () => {
        const token = auth ? await ensureFreshToken() : null
        client.connectHeaders = token ? { Authorization: `Bearer ${token}` } : {}
      },
      onStompError: fail,
      onWebSocketClose: fail,
      onConnect: () => {
        failures = 0
        setFailed(false)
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
      active = false
      void client.deactivate()
    }
  }, [topic, auth, headers, maxFailures, generation])

  const reconnect = useCallback(() => {
    setFailed(false)
    setGeneration((g) => g + 1)
  }, [])
  return { failed, reconnect }
}
