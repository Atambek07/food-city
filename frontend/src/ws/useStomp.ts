import { useEffect, useRef } from 'react'
import { Client } from '@stomp/stompjs'
import { ensureFreshToken } from '../api/client'

/**
 * Подписка на STOMP-топик order-service (`/order/ws`, docs/architecture.md §5).
 * JWT уходит в CONNECT (решение AT-00 №28), перед каждым (пере)подключением — свежий access.
 * Переподключение — встроенное в stompjs (5 с).
 */
export function useStomp<T>(topic: string | null, onMessage: (payload: T) => void): void {
  const handler = useRef(onMessage)
  handler.current = onMessage

  useEffect(() => {
    if (!topic) return
    const scheme = location.protocol === 'https:' ? 'wss' : 'ws'
    const client = new Client({
      brokerURL: `${scheme}://${location.host}/order/ws`,
      reconnectDelay: 5000,
      beforeConnect: async () => {
        const token = await ensureFreshToken()
        client.connectHeaders = token ? { Authorization: `Bearer ${token}` } : {}
      },
      onConnect: () => {
        client.subscribe(topic, (message) => {
          try {
            handler.current(JSON.parse(message.body) as T)
          } catch (e) {
            console.error('STOMP: не JSON в', topic, e)
          }
        })
      },
    })
    client.activate()
    return () => {
      void client.deactivate()
    }
  }, [topic])
}
