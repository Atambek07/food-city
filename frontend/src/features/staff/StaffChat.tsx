import { useEffect, useRef, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, type OrderSchemas } from '../../api/client'
import { useClaims } from '../../auth/RequireRole'
import { Dialog } from '../../components/Dialog'
import { QueryState } from '../../components/QueryState'
import { useStomp } from '../../ws/useStomp'
import { ShiftBar } from './ShiftBar'
import { bishkekParts, hhmm } from '../../components/bishkekTime'
import { problemText } from '../../api/problem'

const url = '/api/staff/chat'

export function StaffChatButton() {
  const { t } = useTranslation()
  const [open, setOpen] = useState(false)
  return (
    <>
      <button type="button" className="btn min-h-12 border border-cream/60" onClick={() => setOpen(true)}>{t('staffChat.title')}</button>
      {open && (
        <Dialog title={t('staffChat.title')} onClose={() => setOpen(false)}>
          <ShiftBar />
          <StaffChat />
          <button type="button" className="btn btn-secondary mt-3 min-h-12" onClick={() => setOpen(false)}>{t('staff.back')}</button>
        </Dialog>
      )}
    </>
  )
}

export function StaffChat() {
  const { t } = useTranslation()
  const { sub } = useClaims()
  const [peer, setPeer] = useState('')
  const contacts = useQuery({
    queryKey: ['staffChat', sub, 'contacts'],
    gcTime: 0,
    queryFn: () => api<OrderSchemas['ChatContact'][]>('order', url + '/contacts'),
    refetchInterval: 30_000,
  })
  const available = !peer || contacts.data?.some(c => String(c.userId) === peer)
  return (
    <section className="grid grid-cols-1 gap-3 pt-3">
      <label>{t('staffChat.peer')}
        <select className="field mt-1 min-h-12" value={peer} onChange={e => setPeer(e.target.value)}>
          <option value="">{t('staffChat.all')}</option>
          {contacts.data?.map(c => <option key={c.userId} value={c.userId}>{c.name} · {t(`role.${c.role}`)}</option>)}
          {!available && <option value={peer} disabled>{t('staffChat.off')}</option>}
        </select>
      </label>
      {contacts.error ? <p role="alert">{problemText(contacts.error, t)}</p> :
        <Conversation key={peer} peer={peer} available={!!available} />}
    </section>
  )
}

function Conversation({ peer, available }: { peer: string; available: boolean }) {
  const { t } = useTranslation()
  const { sub } = useClaims()
  const client = useQueryClient()
  const [text, setText] = useState('')
  const list = useRef<HTMLOListElement>(null)
  const queryKey = ['staffChat', sub, peer]
  const history = useQuery({
    queryKey,
    queryFn: () => api<OrderSchemas['StaffMessage'][]>('order', peer ? url + '?with=' + peer : url),
    refetchInterval: 30_000,
    gcTime: 0,
  })
  const refresh = () => void client.invalidateQueries({ queryKey })
  useStomp<{ kind?: string }>(peer ? `/topic/staff/${sub}` : '/topic/staff-chat', event => {
    if (event.kind === 'chat') refresh()
  }, { onConnect: refresh })
  const lastId = history.data?.at(-1)?.id
  useEffect(() => {
    if (list.current) list.current.scrollTop = list.current.scrollHeight
  }, [lastId])
  const send = useMutation({
    mutationFn: () => api('order', url, {
      method: 'POST', body: JSON.stringify({ toUserId: peer ? Number(peer) : null, text: text.trim() }),
    }),
    onSuccess: () => { setText(''); refresh() },
  })
  return (
    <>
      <QueryState isLoading={history.isLoading} error={history.error} onRetry={() => void history.refetch()} />
      <ol ref={list} role="log" aria-label={t('staffChat.title')} className="grid max-h-[40dvh] grid-cols-1 gap-2 overflow-y-auto">
        {!history.error && history.data?.map(m => (
          <li key={m.id} className="rounded-xl bg-cream p-3 text-ink">
            <strong>{m.fromName}</strong> <time className="text-sm text-muted" dateTime={m.createdAt}>{hhmm(bishkekParts(Date.parse(m.createdAt)).minutes)}</time>
            <p className="whitespace-pre-wrap wrap-anywhere">{m.text}</p>
          </li>
        ))}
      </ol>
      <form className="grid gap-2" onSubmit={e => { e.preventDefault(); if (available && text.trim() && !send.isPending) send.mutate() }}>
        <label>{t('staffChat.message')}
          <input className="field mt-1 min-h-12" maxLength={1000} value={text} disabled={!available || send.isPending} onChange={e => setText(e.target.value)} />
        </label>
        {send.error && <p role="alert">{problemText(send.error, t)}</p>}
        <button className="btn btn-primary min-h-12" disabled={!available || !text.trim() || send.isPending}>{t('requests.send')}</button>
      </form>
    </>
  )
}
