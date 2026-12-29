import { useState, type ReactNode } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api } from '../../api/client'
import { QueryState } from '../../components/QueryState'
import { problemText } from '../../api/problem'

interface Props<T extends { id: number }, R> {
  title: string
  /** Путь ресурса core-service, например `/api/admin/halls`. */
  path: string
  /** Запрос списка, если с фильтром (`?role=COOK`). */
  listQuery?: string
  columns: { header: string; cell: (row: T) => ReactNode }[]
  /** Пустая форма «Добавить». */
  empty: R
  /** Строка → тело PUT. Поля, которых нет в форме, переносятся как есть: PUT заменяет запись целиком. */
  toRequest: (row: T) => R
  form: (value: R, onChange: (patch: Partial<R>) => void, isNew: boolean) => ReactNode
  /** Тело перед отправкой (например, пустой пароль → null). */
  beforeSave?: (value: R, isNew: boolean) => unknown
  filters?: ReactNode
  rowActions?: (row: T) => ReactNode
  canDelete?: (row: T) => boolean
}

/** Список + форма добавления/изменения + удаление для одного раздела админки (CRUD /api/admin/*). */
export function AdminCrud<T extends { id: number }, R>({ title, path, listQuery = '', columns, empty, toRequest, form, beforeSave, filters, rowActions, canDelete }: Props<T, R>) {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const [editing, setEditing] = useState<{ id: number | null; value: R } | null>(null)
  const list = useQuery({ queryKey: ['admin', path, listQuery], queryFn: () => api<T[]>('core', path + listQuery) })
  const done = () => queryClient.invalidateQueries({ queryKey: ['admin', path] })
  const save = useMutation({
    mutationFn: ({ id, value }: { id: number | null; value: R }) =>
      api<T>('core', id === null ? path : `${path}/${id}`, { method: id === null ? 'POST' : 'PUT', body: JSON.stringify(beforeSave ? beforeSave(value, id === null) : value) }),
    onSuccess: () => {
      setEditing(null)
      return done()
    },
  })
  const remove = useMutation({ mutationFn: (id: number) => api('core', `${path}/${id}`, { method: 'DELETE' }), onSuccess: done })
  const error = save.error ?? remove.error

  return (
    <section aria-labelledby="admin-section">
      <div className="mb-4 flex flex-wrap items-end gap-3">
        <h2 id="admin-section" className="mr-auto text-2xl font-semibold">{title}</h2>
        {filters}
        <button type="button" onClick={() => setEditing({ id: null, value: empty })} className="btn btn-primary">{t('admin.add')}</button>
      </div>
      {error && <p role="alert" className="mb-3 rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(error, t)}</p>}
      {editing && (
        <form
          aria-label={editing.id === null ? t('admin.add') : t('admin.edit')}
          className="mb-4 grid gap-3 rounded-2xl bg-white p-4 sm:grid-cols-2"
          onSubmit={(e) => {
            e.preventDefault()
            save.mutate(editing)
          }}
        >
          {form(editing.value, (patch) => setEditing((cur) => cur && { ...cur, value: { ...cur.value, ...patch } }), editing.id === null)}
          <div className="flex gap-2 sm:col-span-2">
            <button type="submit" disabled={save.isPending} className="btn btn-primary">{t('admin.save')}</button>
            <button type="button" onClick={() => setEditing(null)} className="btn btn-secondary">{t('admin.cancel')}</button>
          </div>
        </form>
      )}
      <QueryState isLoading={list.isLoading} error={list.error} onRetry={() => void list.refetch()} />
      {list.data && (
        <div className="overflow-x-auto rounded-2xl bg-white">
          <table className="w-full text-left">
            <thead className="bg-st-new text-sm">
              <tr>
                {columns.map((c) => <th key={c.header} scope="col" className="px-2.5 py-3">{c.header}</th>)}
                <th scope="col" className="p-3">{t('admin.actions')}</th>
              </tr>
            </thead>
            <tbody>
              {list.data.map((row) => (
                <tr key={row.id} className="border-t border-st-new">
                  {/* короткие значения (номер, зал, «да») не переносим: таблица прокручивается вбок */}
                  {columns.map((c) => <td key={c.header} className="whitespace-nowrap px-2.5 py-3">{c.cell(row)}</td>)}
                  <td className="p-2">
                    <div className="flex gap-2 whitespace-nowrap">
                      {rowActions?.(row)}
                      <button type="button" onClick={() => setEditing({ id: row.id, value: toRequest(row) })} className="btn btn-secondary">{t('admin.edit')}</button>
                      {(canDelete?.(row) ?? true) && (
                        <button type="button" disabled={remove.isPending} onClick={() => window.confirm(t('admin.confirmDelete')) && remove.mutate(row.id)} className="btn btn-secondary">
                          {t('admin.delete')}
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {list.data.length === 0 && <p className="p-3 text-muted">{t('admin.empty')}</p>}
        </div>
      )}
    </section>
  )
}
