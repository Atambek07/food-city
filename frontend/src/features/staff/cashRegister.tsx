import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'

type Register = OrderSchemas['OpenRegister']
const KEY = 'fc.cashRegister'

/** Касса, куда официант относит наличные (R4b-2); null — сервер возьмёт единственную открытую. */
export function cashShiftId(): number | null {
  const v = localStorage.getItem(KEY)
  return v ? Number(v) : null
}

/** Тело оплаты: к наличным добавляется выбранная касса. */
export function withRegister<T extends { method: string }>(body: T): T & { cashShiftId?: number } {
  const id = body.method === 'CASH' ? cashShiftId() : null
  return id ? { ...body, cashShiftId: id } : body
}

/**
 * Выбор кассы для наличных: официант отдаёт деньги кассиру и берёт сдачу (владелец 27.12). Виден, только когда
 * открыто несколько касс; закрытая выбранная касса забывается.
 */
const useRegisters = () => useQuery({
  queryKey: ['cashRegisters'],
  queryFn: () => api<Register[]>('order', '/api/staff/cash-registers'),
  refetchInterval: 60_000,
})

/** false — открытых касс нет и наличные некуда сдать; пока не знаем — считаем, что можно (решит сервер). */
export function useCashAccepted(): boolean {
  const registers = useRegisters()
  return !registers.data || registers.data.length > 0
}

export function CashRegisterPicker() {
  const { t } = useTranslation()
  const [selected, setSelected] = useState(cashShiftId)
  const registers = useRegisters()
  const list = registers.data ?? []
  useEffect(() => {
    if (registers.data && selected !== null && !registers.data.some((r) => r.id === selected)) {
      localStorage.removeItem(KEY)
      setSelected(null)
    }
  }, [registers.data, selected])

  if (registers.data && list.length === 0) {
    return <p role="status" className="mx-4 mt-2 rounded-xl bg-st-cooking px-3 py-2 text-sm font-medium text-st-cooking-ink">{t('cashRegister.none')}</p>
  }
  if (list.length < 2) return null
  return (
    <label className="mx-4 mt-3 flex items-center gap-2 font-medium">{t('cashRegister.label')}
      <select
        value={selected ?? ''}
        onChange={(e) => {
          const id = e.target.value ? Number(e.target.value) : null
          if (id) localStorage.setItem(KEY, String(id))
          else localStorage.removeItem(KEY)
          setSelected(id)
        }}
        className="field flex-1"
      >
        <option value="">{t('cashRegister.choose')}</option>
        {list.map((r) => <option key={r.id} value={r.id}>{r.cashierName ?? t('cashRegister.fallback', { id: r.id })}</option>)}
      </select>
    </label>
  )
}
