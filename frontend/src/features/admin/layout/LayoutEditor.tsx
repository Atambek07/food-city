import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import { api, type Schemas } from '../../../api/client'
import { QueryState } from '../../../components/QueryState'
import { useLocalized } from '../../../components/useLocalized'
import { CheckField, SelectField, TextField } from '../Fields'
import { SEAT_TYPES } from '../seatTypes'
import { FloorCanvas } from './FloorCanvas'
import { problemText } from '../../../api/problem'

type Item = Schemas['LayoutRequest']['tables'][number]
type Table = Schemas['Table']
const tablesPath = '/api/admin/tables'
const zonesPath = '/api/admin/zones'

function draft(rows: Table[]): Item[] {
  return rows.filter(row => row.active).map(({ id, version, qrToken: _token, ...table }) => ({ id, version, table }))
}

export function LayoutEditor() {
  const hallId = Number(useParams().id)
  const filter = '?hallId=' + hallId
  const tables = useQuery({ queryKey: ['admin', tablesPath, filter], queryFn: () => api<Table[]>('core', tablesPath + filter) })
  const zones = useQuery({ queryKey: ['admin', zonesPath, ''], queryFn: () => api<Schemas['Zone'][]>('core', zonesPath) })
  if (!tables.data || !zones.data) return <QueryState isLoading={tables.isLoading || zones.isLoading}
    error={tables.error ?? zones.error} onRetry={() => { tables.refetch(); zones.refetch() }} />
  return <Editor key={hallId} hallId={hallId} rows={tables.data} zones={zones.data.filter(z => z.hallId === hallId)} />
}

function Editor({ hallId, rows, zones }: { hallId: number; rows: Table[]; zones: Schemas['Zone'][] }) {
  const { t } = useTranslation()
  const l = useLocalized()
  const client = useQueryClient()
  const [changes, setItems] = useState<Item[] | null>(null)
  const items = changes ?? draft(rows)
  const [selected, select] = useState(0)
  const [list, setList] = useState(false)
  const [zoom, setZoom] = useState(1)
  const active = items.filter(item => item.table.active)
  const current = active[selected]
  const save = useMutation({
    mutationFn: () => api<Table[]>('core', `/api/admin/halls/${hallId}/layout`, {
      method: 'PUT', body: JSON.stringify({ tables: items }),
    }),
    onSuccess: data => {
      client.setQueryData(['admin', tablesPath, '?hallId=' + hallId], data)
      setItems(null)
      select(0)
      client.invalidateQueries({ queryKey: ['admin', tablesPath] })
      client.invalidateQueries({ queryKey: ['admin', zonesPath] })
    },
  })
  function patch(item: Item, changes: Partial<Item['table']>) {
    save.reset()
    setItems(items.map(row => row === item ? { ...row, table: { ...row.table, ...changes } } : row))
  }
  function add() {
    save.reset()
    let n = 1
    while (rows.some(r => r.number === String(n)) || items.some(r => r.table.number === String(n))) n++
    setItems([...items, { table: { hallId, number: String(n), capacity: 1, active: true, bookable: false,
      demo: false, shape: 'RECT', x: 500, y: 500, width: 100, height: 80, rotation: 0 } }])
    select(active.length)
  }
  const table = current?.table
  const change = (changes: Partial<Item['table']>) => patch(current, changes)
  return <section>
    <h2 className="mb-4 text-2xl font-semibold">{t('layout.title')} · {t('admin.hall')} #{hallId}</h2>
    <fieldset disabled={save.isPending} className="min-w-0">
      <div className="mb-3 flex flex-wrap items-center gap-3">
        <button className="btn btn-secondary" onClick={add}>{t('layout.add')}</button>
        <button className="btn btn-secondary" onClick={() => setList(!list)}>{t(list ? 'layout.plan' : 'layout.list')}</button>
        {!list && <label>{t('layout.zoom')} {Math.round(zoom * 100)}%
          <input className="mx-2 align-middle" type="range" min=".5" max="3" step=".25" value={zoom} onChange={e => setZoom(Number(e.target.value))} />
        </label>}
        <button className="btn btn-primary ml-auto" onClick={() => save.mutate()}>{t('admin.save')}</button>
      </div>
      {items.filter(item => !item.table.active).map(item =>
        <button key={item.id} className="btn btn-secondary mb-2 mr-2" onClick={() => patch(item, { active: true })}>
          {t('layout.restore')} {item.table.number}
        </button>)}
      {save.error && <p role="alert" className="bg-st-cancel p-3">{problemText(save.error, t)}</p>}
      {save.isSuccess && <p role="status">{t('layout.saved')}</p>}
      <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_21rem]">
        <div className="min-w-0 overflow-auto">
          {list ? <table className="w-full bg-white text-left">
            <thead><tr>{[t('admin.number'), 'X', 'Y', t('admin.capacity'), t('layout.rotation')].map(h => <th key={h}>{h}</th>)}</tr></thead>
            <tbody>{active.map(({ table: row }, i) => <tr key={i}>
              <td><button className="btn btn-secondary aria-pressed:ring-2" aria-pressed={selected === i}
                onClick={() => select(i)}>{row.number} {row.demo && 'DEMO'}</button></td>
              <td>{row.x ?? '—'}</td><td>{row.y ?? '—'}</td><td>{row.capacity}</td><td>{row.rotation}°</td>
            </tr>)}</tbody>
          </table> : <>
            <p className="mb-2 text-sm">{t('layout.hint')}</p>
            <FloorCanvas tables={active.map(row => row.table)} readOnly={false} zoom={zoom} selected={selected}
              onSelect={select} onMove={(i, x, y) => patch(active[i], { x, y })} />
          </>}
        </div>
        {table && <div className="grid grid-cols-2 content-start gap-3 rounded-2xl bg-white p-4">
          <div className="col-span-2"><SelectField label={t('layout.select')} value={selected} onChange={s => select(Number(s))}>
            {active.map((row, i) => <option key={i} value={i}>{row.table.number} {row.table.demo && 'DEMO'}</option>)}
          </SelectField></div>
          <TextField label={t('admin.number')} value={table.number} maxLength={20} onChange={number => change({ number })} />
          <TextField type="number" min={1} label={t('admin.capacity')} value={table.capacity} onChange={s => change({ capacity: Number(s) })} />
          {(['x', 'y', 'width', 'height', 'rotation'] as const).map(k =>
            <TextField key={k} type="number" label={k === 'x' || k === 'y' ? k.toUpperCase() : t('layout.' + k)}
              min={k === 'width' || k === 'height' ? 0.01 : 0} max={k === 'rotation' ? 359 : 1000} step={k === 'rotation' ? 1 : 0.01}
              value={table[k] ?? ''} onChange={s => change({ [k]: s === '' ? null : Number(s) })} />)}
          <button className="btn btn-secondary self-end" onClick={() => change({ rotation: ((table.rotation ?? 0) + 15) % 360 })}>{t('layout.rotate')}</button>
          <SelectField label={t('layout.shape')} value={table.shape ?? ''} onChange={s => change({ shape: (s || null) as Table['shape'] })}>
            <option value="">—</option><option value="RECT">{t('layout.RECT')}</option><option value="ROUND">{t('layout.ROUND')}</option>
          </SelectField>
          <SelectField label={t('admin.zone')} value={table.zoneId ?? ''} onChange={s => change({ zoneId: Number(s) || null })}>
            <option value="">{t('admin.noZone')}</option>
            {zones.map(z => <option key={z.id} value={z.id}>{l(z.name)}</option>)}
          </SelectField>
          <div className="col-span-2"><SelectField label={t('admin.seatType')} value={table.seatType ?? ''} onChange={s => change({ seatType: (s || null) as Table['seatType'] })}>
            <option value="">{t('admin.seatTypeNone')}</option>
            {SEAT_TYPES.map(st => <option key={st} value={st}>{t(`admin.seatTypes.${st}`)}</option>)}
          </SelectField></div>
          <CheckField label={t('admin.demo')} checked={!!table.demo} onChange={demo => change({ demo })} />
          <CheckField label={t('admin.bookable')} checked={table.bookable} onChange={bookable => change({ bookable })} />
          <button className="btn btn-secondary col-span-2" onClick={() => {
            save.reset()
            if (current.id) change({ active: false })
            else setItems(items.filter(item => item !== current))
            select(0)
          }}>{t('layout.remove')}</button>
        </div>}
      </div>
    </fieldset>
  </section>
}
