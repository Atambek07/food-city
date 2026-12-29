import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes, useLocation } from 'react-router'
import i18n from '../../i18n'
import { useCart } from '../../stores/cart'
import { useAuth } from '../../stores/auth'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { BookingPage } from './BookingPage'

const AV = '/core/api/booking/availability?date=2026-12-25'
const table = (id: number, hallId: number, number: string, capacity: number) => ({ id, hallId, number, capacity })
const yurta = { id: 7, hallId: 20, name: { kg: 'Юрта', ru: 'Юрта' }, capacity: 14, tableIds: [1, 2] }
const reservation = (patch: Record<string, unknown> = {}) => ({
  id: 5, publicToken: 'tok', hallId: 20, startsAt: '2026-12-25T19:00:00+06:00', endsAt: '2026-12-25T21:00:00+06:00', guests: 4,
  name: 'Айбек', phone: '+996 *** ** 56', status: 'PENDING', createdAt: '2026-12-24T15:10:00+06:00', version: 0, ...patch,
})

function Where() {
  const l = useLocation()
  return <p>адрес {l.pathname}{l.search}</p>
}
function renderBooking(query: string) {
  return renderWithProviders(
    <Routes>
      <Route path="/booking" element={<BookingPage />} />
      <Route path="*" element={<Where />} />
    </Routes>,
    `/booking?${query}`,
  )
}

describe('BookingPage', () => {
  beforeEach(async () => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2026-12-24T15:10:00+06:00'))
    await i18n.changeLanguage('ru')
    useCart.getState().clear()
  })
  afterEach(() => {
    useAuth.getState().logout()
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  it('шаг 1 → места этажа → карточка → контакты → заявка без депозита, переход на /b/{token}', async () => {
    const fetchMock = mockFetch({
      [`GET ${AV}&time=19:00&duration=2&guests=4`]: { startsAt: '', endsAt: '', tables: [table(2, 20, '2-03', 6), table(3, 30, '3-04', 6)], zones: [yurta] },
      'POST /core/api/reservations': reservation(),
    })
    const user = userEvent.setup()
    renderBooking('date=2026-12-25&guests=4')
    expect(screen.getByRole('heading', { name: 'Бронь стола' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Показать места' })).toBeDisabled()
    expect(screen.getByRole('button', { name: /^2 этаж/ })).toHaveAttribute('aria-pressed', 'true')
    await user.click(screen.getByRole('button', { name: '19:00' }))
    expect(screen.getByText('19:00–21:00')).toBeInTheDocument()
    await user.click(await screen.findByRole('button', { name: 'Показать места · 2 варианта' }))

    expect(screen.getByRole('heading', { name: 'Где сесть' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Зона «Юрта»/ })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Стол 3-04/ })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /Стол 2-03/ }))
    const sheet = screen.getByRole('dialog', { name: 'Стол 2-03' })
    expect(within(sheet).queryByText('Депозит')).not.toBeInTheDocument()
    await user.click(within(sheet).getByRole('button', { name: 'Выбрать это место' }))

    expect(screen.getByRole('heading', { name: 'Почти готово' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Стол 2-03 · 2 этаж/ })).toBeInTheDocument()
    await user.type(screen.getByLabelText('Имя'), 'Айбек')
    await user.type(screen.getByLabelText('Телефон'), '700123456')
    await user.type(screen.getByLabelText('Повод'), 'день рождения')
    const submit = screen.getByRole('button', { name: 'Отправить заявку' })
    expect(submit).toBeDisabled()
    await user.click(screen.getByRole('checkbox'))
    await user.click(submit)
    expect(await screen.findByText('адрес /b/tok')).toBeInTheDocument()
    expect(bodyOf(fetchMock, 'POST /core/api/reservations')).toEqual({
      date: '2026-12-25', time: '19:00', durationHours: 2, guests: 4, occasion: 'день рождения', name: 'Айбек', phone: '+996700123456',
      comment: null, tableId: 2, zoneId: null, lang: 'ru', preorder: null, consent: true,
    })
  })

  it.each(['Гость', 'CASHIER'])('зона с депозитом, %s — предзаказ из корзины доступен только кассиру', async (role) => {
    const cashier = role === 'CASHIER'
    if (cashier) loginAs({ role })
    useCart.getState().add({ venueSlug: 'kese', dishId: 101, name: { kg: 'Лагман', ru: 'Лагман' }, optionIds: [], optionNames: [], unitCents: 35000 })
    const fetchMock = mockFetch({
      [`GET ${AV}&time=19:00&duration=2&guests=4`]: { startsAt: '', endsAt: '', tables: [table(2, 20, '2-03', 6)], zones: [yurta] },
      'POST /core/api/reservations': reservation({ status: 'AWAITING_DEPOSIT', zoneId: 7, deposit: { amount: '2000.00', paymentId: 55, status: 'UNPAID' } }),
    })
    const user = userEvent.setup()
    renderBooking('date=2026-12-25&time=19:00&guests=4&step=2')
    await user.click(await screen.findByRole('button', { name: /Зона «Юрта»/ }))
    const sheet = screen.getByRole('dialog', { name: 'Зона «Юрта»' })
    expect(sheet).toHaveTextContent('бронируется целиком, столов в зоне: 2')
    expect(sheet).toHaveTextContent('Отмена раньше чем за 24 ч — вернём полностью')
    await user.click(within(sheet).getByRole('button', { name: 'Выбрать это место' }))

    expect(screen.getByText(/Позже или неявка — не возвращается/)).toBeInTheDocument()
    await user.type(screen.getByLabelText('Имя'), 'Айбек')
    await user.type(screen.getByLabelText('Телефон'), '700123456')
    const online = screen.queryByRole('radio', { name: 'Оплачу онлайн' })
    if (cashier) await user.click(online!)
    else expect(online).not.toBeInTheDocument()
    await user.click(screen.getByRole('checkbox', { name: /согласен/ }))
    await user.click(screen.getByRole('button', { name: 'Оплатить депозит и отправить' }))
    expect(await screen.findByText('адрес /pay/55?token=tok&kind=reservation')).toBeInTheDocument()
    expect(bodyOf(fetchMock, 'POST /core/api/reservations')).toMatchObject({
      zoneId: 7, tableId: null, preorder: cashier ? { items: [{ dishId: 101, qty: 1, optionIds: [] }], paymentMethod: 'ONLINE' } : null,
    })
    expect(useCart.getState().lines).toHaveLength(cashier ? 0 : 1)
  })

  it('место заняли (409): причина сервера и похожие свободные места', async () => {
    const fetchMock = vi.fn(async (_url: string, init?: RequestInit) => {
      if (init?.method === 'POST') return new Response(JSON.stringify({ type: '/problems/place-taken', title: 'Conflict', status: 409, detail: 'Стол уже забронирован на это время' }), { status: 409 })
      return new Response(JSON.stringify({ startsAt: '', endsAt: '', tables: [table(2, 20, '2-03', 6), table(4, 20, '2-06', 6)], zones: [] }), { status: 200 })
    })
    vi.stubGlobal('fetch', fetchMock)
    const user = userEvent.setup()
    renderBooking('date=2026-12-25&time=19:00&guests=4&step=3&place=t2')
    await user.type(await screen.findByLabelText('Имя'), 'Айбек')
    await user.type(screen.getByLabelText('Телефон'), '700123456')
    await user.click(screen.getByRole('checkbox', { name: /согласен/ }))
    await user.click(screen.getByRole('button', { name: 'Отправить заявку' }))
    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('Стол 2-03 уже заняли')
    expect(alert).toHaveTextContent('Стол уже забронирован на это время')
    await user.click(within(alert).getByRole('button', { name: 'Стол 2-06 · до 6' }))
    expect(screen.getByRole('button', { name: /Стол 2-06 · 2 этаж/ })).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('нет мест: честная причина и ближайшее свободное время кнопкой', async () => {
    const empty = { startsAt: '', endsAt: '', tables: [], zones: [] }
    mockFetch({
      [`GET ${AV}&time=19:00&duration=2&guests=12`]: empty,
      [`GET ${AV}&time=18:30&duration=2&guests=12`]: empty,
      [`GET ${AV}&time=19:30&duration=2&guests=12`]: { ...empty, tables: [table(9, 20, '2-08', 12)] },
      [`GET ${AV}&time=18:00&duration=2&guests=12`]: empty,
      [`GET ${AV}&time=20:00&duration=2&guests=12`]: empty,
    })
    const user = userEvent.setup()
    renderBooking('date=2026-12-25&time=19:00&guests=12&step=2')
    expect(await screen.findByRole('heading', { name: /19:00 мест для 12 гостей нет/ })).toBeInTheDocument()
    await user.click(await screen.findByRole('button', { name: '19:30' }))
    expect(await screen.findByRole('button', { name: /Стол 2-08/ })).toBeInTheDocument()
  })

  it('409 не про место (лимит броней на телефон) — только текст сервера, без «заняли» и альтернатив', async () => {
    vi.stubGlobal('fetch', vi.fn(async (_url: string, init?: RequestInit) => init?.method === 'POST'
      ? new Response(JSON.stringify({ type: '/problems/conflict', title: 'Conflict', status: 409, detail: 'На этот номер уже 2 активные брони' }), { status: 409 })
      : new Response(JSON.stringify({ startsAt: '', endsAt: '', tables: [table(2, 20, '2-03', 6), table(4, 20, '2-06', 6)], zones: [] }), { status: 200 })))
    const user = userEvent.setup()
    renderBooking('date=2026-12-25&time=19:00&guests=4&step=3&place=t2')
    await user.type(await screen.findByLabelText('Имя'), 'Айбек')
    await user.type(screen.getByLabelText('Телефон'), '700123456')
    await user.click(screen.getByRole('checkbox', { name: /согласен/ }))
    await user.click(screen.getByRole('button', { name: 'Отправить заявку' }))
    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('На этот номер уже 2 активные брони')
    expect(alert).not.toHaveTextContent('уже заняли')
    expect(within(alert).queryByRole('button')).not.toBeInTheDocument()
  })

  it('кассир бронирует по телефону: без /api/me и без своего JWT; клиент — с JWT и автозаполнением', async () => {
    for (const role of ['CASHIER', 'CUSTOMER']) {
      loginAs({ role })
      useCart.getState().add({ venueSlug: 'kese', dishId: 101, name: { kg: 'Лагман', ru: 'Лагман' }, optionIds: [], optionNames: [], unitCents: 35000 })
      const fetchMock = mockFetch({
        [`GET ${AV}&time=19:00&duration=2&guests=4`]: { startsAt: '', endsAt: '', tables: [table(2, 20, '2-03', 6)], zones: [] },
        'GET /core/api/me': { id: 7, name: 'Айбек', phone: '+996700123456', role: 'CUSTOMER', active: true, lang: 'ru' },
        'POST /core/api/reservations': reservation(),
      })
      const user = userEvent.setup()
      const view = renderBooking('date=2026-12-25&time=19:00&guests=4&step=3&place=t2')
      const name = await screen.findByLabelText('Имя')
      if (role === 'CASHIER') {
        await user.type(name, 'Гость')
        await user.type(screen.getByLabelText('Телефон'), '700123456')
      } else {
        await vi.waitFor(() => expect(name).toHaveValue('Айбек'))
      }
      await user.click(screen.getByRole('checkbox', { name: /согласен/ }))
      await user.click(screen.getByRole('button', { name: 'Отправить заявку' }))
      await screen.findByText('адрес /b/tok')
      expect(bodyOf(fetchMock, 'POST /core/api/reservations')).toMatchObject({ preorder: role === 'CUSTOMER' ? null : { paymentMethod: 'CASH' } })
      const post = fetchMock.mock.calls.find(([, init]) => init?.method === 'POST')!
      const auth = new Headers(post[1]!.headers).get('Authorization')
      const meCalled = fetchMock.mock.calls.some(([url]) => url === '/core/api/me')
      expect({ role, auth: !!auth, meCalled }).toEqual({ role, auth: role === 'CUSTOMER', meCalled: role === 'CUSTOMER' })
      view.unmount()
      useAuth.getState().logout()
    }
  })
})
