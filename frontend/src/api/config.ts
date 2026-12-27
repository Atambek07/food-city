import { useQuery } from '@tanstack/react-query'
import { api, type OrderSchemas } from './client'

/** Публичные флаги order-service (`GET /api/config`, ТЗ v1.0 §3). Пока ответа нет — считаем QR-заказ выключенным. */
export function usePublicConfig() {
  const config = useQuery({
    queryKey: ['public-config'],
    queryFn: () => api<OrderSchemas['PublicConfig']>('order', '/api/config', { auth: false }),
    staleTime: 5 * 60_000,
  })
  return { guestQrOrdering: config.data?.guestQrOrdering === true }
}
