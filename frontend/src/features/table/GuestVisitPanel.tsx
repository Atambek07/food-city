import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, ApiError, type OrderSchemas as Schemas } from '../../api/client'
import { problemText } from '../../api/problem'
import { bishkekParts, hhmm } from '../../components/bishkekTime'
import { useLocalized } from '../../components/useLocalized'
import { useMoney } from '../../components/useMoney'

type GuestVisit = Schemas['GuestVisit']
type CallType = Schemas['GuestCall']['type']

const CHIP: Record<Schemas['GuestItem']['status'], string> = {
  WAITING: 'bg-st-new text-st-new-ink',
  ACCEPTED: 'bg-st-new text-st-new-ink',
  COOKING: 'bg-st-cooking text-st-cooking-ink',
  READY: 'bg-st-ready text-st-ready-ink',
  SERVED: 'bg-st-ready text-st-ready-ink',
}

const time = (iso: string) => hhmm(bishkekParts(Date.parse(iso)).minutes)

/** Визит стола для гостя; тот же ключ у страницы стола — запрос один. */
export function useGuestVisit(qrToken: string) {
  return useQuery({
    queryKey: ['guest-visit', qrToken],
    queryFn: () => api<GuestVisit>('order', `/api/guest/tables/${encodeURIComponent(qrToken)}`, { auth: false }),
    retry: false,
    refetchInterval: 15_000,
  })
}

/**
 * Посещение стола глазами гостя (R7, ТЗ v1.0 §6.8): блюда и их этапы, вызов официанта, счёт, пожелание.
 * Обновляется раз в 15 с; обращения идут к токену текущего визита — после закрытия стола телефон ничего не может.
 */
export function GuestVisitPanel({ qrToken }: { qrToken: string }) {
  const { t } = useTranslation()
  const l = useLocalized()
  const money = useMoney()
  const queryClient = useQueryClient()
  const key = ['guest-visit', qrToken]
  const [wish, setWish] = useState<string | null>(null)
  const [sent, setSent] = useState<CallType | null>(null)
  const visit = useGuestVisit(qrToken)
  const send = useMutation({
    mutationFn: (body: { type: CallType; text?: string }) =>
      api<GuestVisit>('order', `/api/guest/visits/${encodeURIComponent(visit.data!.token)}/requests`, {
        method: 'POST', auth: false, body: JSON.stringify(body),
      }),
    onSuccess: (data, body) => {
      queryClient.setQueryData(key, data)
      setSent(body.type)
      if (body.type === 'GUEST_WISH') setWish(null)
    },
  })

  if (visit.isLoading) return <div role="status" aria-label={t('app.loading')} className="h-40 animate-pulse rounded-2xl bg-white/70" />
  if (visit.error instanceof ApiError && visit.error.status === 404) {
    return (
      <section className="rounded-2xl bg-white p-5 text-center">
        <h2 className="font-semibold">{t('guestVisit.notOpenTitle')}</h2>
        <p className="mt-1 text-muted">{t('guestVisit.notOpenText')}</p>
      </section>
    )
  }
  if (!visit.data) {
    // без связи кнопка вызова не сработает — говорим это прямо, а не прячем панель
    return (
      <section role="alert" className="grid gap-3 rounded-2xl bg-white p-5 text-center">
        <h2 className="font-semibold">{t('guestVisit.offlineTitle')}</h2>
        <p className="text-muted">{t('guestVisit.offlineText')}</p>
        <button type="button" onClick={() => void visit.refetch()} className="btn btn-secondary min-h-12">{t('app.retry')}</button>
      </section>
    )
  }

  const v = visit.data
  const open = (type: CallType) => v.calls.find((c) => c.type === type && c.status === 'OPEN')
  const call = open('GUEST_CALL')
  const bill = open('GUEST_BILL')
  const paid = v.status === 'PAID'

  return (
    <section aria-labelledby="guest-visit" className="grid gap-4 rounded-2xl bg-white p-5">
      <h2 id="guest-visit" className="text-lg font-semibold">{t('guestVisit.title')}</h2>
      {v.items.length === 0 ? <p className="text-muted">{t('guestVisit.noItems')}</p> : (
        <ul className="grid gap-2">
          {v.items.map((item) => (
            <li key={item.id} className="flex flex-wrap items-start justify-between gap-x-3 gap-y-1">
              {/* длинное KG-название уходило в три строки рядом с чипом — теперь чип переносится под название */}
              <span className="min-w-[10rem] flex-1">{l(item.name)} <span className="whitespace-nowrap text-muted tabular-nums">×{item.qty}</span></span>
              <span className={`shrink-0 rounded-full px-3 py-1 text-sm font-medium ${CHIP[item.status]}`}>
                {t(`guestVisit.item.${item.status}`)}
                {item.etaAt && ` · ${t('guestVisit.eta', { time: time(item.etaAt) })}`}
              </span>
            </li>
          ))}
        </ul>
      )}
      {v.items.length > 0 && (
        <p className="flex justify-between border-t pt-3 font-semibold tabular-nums">
          <span>{paid ? t('guestVisit.paid') : t('guestVisit.due')}</span>
          <span>{money(paid ? v.total : v.amountDue)}</span>
        </p>
      )}

      <div className="grid gap-2" aria-live="polite">
        {call ? (
          <p role="status" className="rounded-xl bg-st-ready p-3 text-st-ready-ink">{t('guestVisit.callSent', { time: time(call.createdAt) })}</p>
        ) : (
          <button type="button" disabled={send.isPending} onClick={() => send.mutate({ type: 'GUEST_CALL' })} className="btn btn-primary min-h-12">{t('guestVisit.call')}</button>
        )}
        {bill ? (
          <p role="status" className="rounded-xl bg-st-ready p-3 text-st-ready-ink">{t('guestVisit.billSent', { time: time(bill.createdAt) })}</p>
        ) : !paid && v.items.length > 0 && (
          <button type="button" disabled={send.isPending} onClick={() => send.mutate({ type: 'GUEST_BILL' })} className="btn btn-secondary min-h-12">{t('guestVisit.bill')}</button>
        )}
        {wish === null ? (
          <button type="button" onClick={() => { setWish(''); setSent(null) }} className="btn btn-secondary min-h-12">{t('guestVisit.wish')}</button>
        ) : (
          <form className="grid gap-2" onSubmit={(e) => { e.preventDefault(); send.mutate({ type: 'GUEST_WISH', text: wish }) }}>
            <label className="grid gap-1 font-medium">{t('guestVisit.wishLabel')}
              <textarea value={wish} onChange={(e) => setWish(e.target.value)} maxLength={300} rows={3} required className="field font-normal" />
            </label>
            <div className="flex gap-2">
              <button type="submit" disabled={send.isPending || !wish.trim()} className="btn btn-primary min-h-12 flex-1">{t('guestVisit.wishSend')}</button>
              <button type="button" onClick={() => setWish(null)} className="btn btn-secondary min-h-12">{t('guestVisit.cancel')}</button>
            </div>
          </form>
        )}
        {sent === 'GUEST_WISH' && !send.isPending && <p role="status" className="text-st-ready-ink">{t('guestVisit.wishSent')}</p>}
        {send.error && <p role="alert" className="rounded-xl bg-st-cancel p-3 text-st-cancel-ink">{problemText(send.error, t)}</p>}
      </div>
    </section>
  )
}
