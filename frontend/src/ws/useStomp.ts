import { useEffect, useRef } from 'react'
import { Client } from '@stomp/stompjs'
import { useAuth } from '../stores/auth'

/**
 * Подписка на STOMP-топик order-service (`/order/ws`, docs/architecture.md §5).
 * JWT уходит в CONNECT (решение AT-00 №28). Переподключение — встроенное в stompjs (5 с).
 */
export function useStomp<T>(topic: string | null, onMessage: (payload: T) => void): void {
  const handler = useRef(onMessage)
  handler.current = onMessage

  useEffect(() => {
    if (!topic) return
    const token = useAuth.getState().accessToken
    const scheme = location.protocol === 'https:' ? 'wss' : 'ws'
    const client = new Client({
      brokerURL: `${scheme}://${location.host}/order/ws`,
      connectHeaders: token ? { Authorization: `Bearer ${token}` } : {},
      reconnectDelay: 5000,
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
