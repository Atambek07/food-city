import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas, type Schemas } from '../../api/client'
import { problemText } from '../../api/problem'
import { QueryState } from '../../components/QueryState'
import { useLocalized } from '../../components/useLocalized'
import { SelectField } from './Fields'

type Waiter = OrderSchemas['AssignedWaiter']
const nameOf = (w: Waiter) => w.userName || '#' + w.userId
const path = '/api/admin/assignments'

function useList<T>(resource: string, filter = '') {
  return useQuery({ queryKey: ['admin', resource, filter], queryFn: () => api<T[]>('core', resource + filter) })
}

export function AssignmentsSection() {
  const { t } = useTranslation()
  const l = useLocalized()
  const halls = useList<Schemas['Hall']>('/api/admin/halls')
  const [selected, select] = useState<number>()
  const hall = selected ?? halls.data?.[0]?.id
  return (
    <section className="grid gap-4">
      <h1 className="text-xl font-semibold">{t('admin.assignments')}</h1>
      <QueryState isLoading={halls.isLoading} error={halls.error} onRetry={() => void halls.refetch()} />
      <SelectField label={t('admin.hall')} value={hall ?? ''} onChange={v => select(Number(v))}>
        {halls.data?.map(h => <option key={h.id} value={h.id}>{l(h.name)}</option>)}
      </SelectField>
      {hall && <HallAssignments key={hall} hall={hall} />}
    </section>
  )
}

function HallAssignments({ hall }: { hall: number }) {
  const { t } = useTranslation()
  const filter = '?hallId=' + hall
  const tables = useList<Schemas['Table']>('/api/admin/tables', filter)
  const zones = useList<Schemas['Zone']>('/api/admin/zones')
  const staff = useQuery({ queryKey: ['admin', path, hall], queryFn: () => api<Waiter[]>('order', path + filter) })
  const [selected, select] = useState<number>()
  if (!staff.data || !tables.data || !zones.data) return (
    <QueryState isLoading={staff.isLoading || tables.isLoading || zones.isLoading}
      error={staff.error ?? tables.error ?? zones.error}
      onRetry={() => { void staff.refetch(); void tables.refetch(); void zones.refetch() }} />
  )
  const waiter = staff.data.find(w => w.shiftId === selected) ?? staff.data[0]
  if (!waiter) return <p>{t('assignment.empty')}</p>
  return (
    <>
      <div className="flex flex-wrap gap-2">
        {staff.data.map(w => (
          <button key={w.shiftId} type="button" aria-pressed={w === waiter} onClick={() => select(w.shiftId)}
            className={`btn min-h-12 ${w === waiter ? 'btn-primary' : 'btn-secondary'}`}>
            {nameOf(w)} · {t(w.status === 'ON_SHIFT' ? 'shift.on' : 'shift.break')} ({w.tables.length})
          </button>
        ))}
      </div>
      <Selection key={waiter.shiftId} waiter={waiter} staff={staff.data}
        tables={tables.data.filter(row => row.hallId === hall && row.active)} zones={zones.data.filter(z => z.hallId === hall)} />
    </>
  )
}

function Selection({ waiter, staff, tables, zones }: {
  waiter: Waiter; staff: Waiter[]; tables: Schemas['Table'][]; zones: Schemas['Zone'][]
}) {
  const { t } = useTranslation()
  const l = useLocalized()
  const client = useQueryClient()
  const [draft, setDraft] = useState<string[]>()
  const selected = draft ?? waiter.tables
  const save = useMutation({
    mutationFn: () => api<void>('order', path + '/' + waiter.shiftId, {
      method: 'PUT', body: JSON.stringify({ tables: selected }),
    }),
    onSuccess: async () => {
      await client.invalidateQueries({ queryKey: ['admin', path] })
      setDraft(undefined)
    },
  })
  const numbers = [...new Set([...tables.map(row => row.number), ...waiter.tables])]
  return (
    <fieldset disabled={save.isPending} className="grid gap-4 rounded-2xl bg-white p-4">
      <legend className="font-semibold">{t('admin.tables')} · {nameOf(waiter)}</legend>
      <div className="flex flex-wrap gap-2">
        {zones.map(zone => {
          const group = tables.filter(row => row.zoneId === zone.id).map(row => row.number)
          return <button key={zone.id} type="button" className="btn btn-secondary min-h-12" disabled={!group.length}
            onClick={() => setDraft([...new Set([...selected, ...group])])}>{t('assignment.zone')} · {l(zone.name)}</button>
        })}
      </div>
      <div className="grid gap-2 sm:grid-cols-3">
        {numbers.map(number => {
          const owner = staff.find(w => w.shiftId !== waiter.shiftId && w.tables.includes(number))
          return (
            <label key={number} className="flex min-h-12 cursor-pointer items-center gap-2 rounded-xl border border-ink/20 px-3">
              <input type="checkbox" className="size-5" checked={selected.includes(number)}
                onChange={e => setDraft(e.target.checked ? [...selected, number] : selected.filter(n => n !== number))} />
              {number}{owner && <span className="text-muted">{nameOf(owner)}</span>}
            </label>
          )
        })}
      </div>
      {save.error && <p role="alert">{problemText(save.error, t)}</p>}
      {save.isSuccess && !draft && <p role="status">{t('assignment.saved')}</p>}
      <button type="button" className="btn btn-primary min-h-12" disabled={!draft} onClick={() => save.mutate()}>{t('admin.save')}</button>
    </fieldset>
  )
}
