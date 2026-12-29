import { afterEach, describe, expect, it, vi } from 'vitest'
import { act, renderHook, screen, within } from '@testing-library/react'
import { mockFetch, renderWithProviders } from '../../test/staff'
import { useStomp } from '../../ws/useStomp'
import { BoardPage, useFreshReady } from './BoardPage'

vi.mock('../../ws/useStomp', () => ({ useStomp: vi.fn() }))

const venue = { venueId: 1, venueName: { kg: 'KESE', ru: 'KESE' } }

describe('BoardPage', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('показывает номера «Готовится» и «Готово» с подписями KG и RU, подписан на /topic/board', async () => {
    mockFetch({ 'GET /order/api/board': { preparing: [{ orderNumber: 'F-0141', ...venue }], ready: [{ orderNumber: 'F-0142', ...venue }] } })
    renderWithProviders(<BoardPage />)
    const ready = await screen.findByRole('region', { name: /^Даяр Готово/ })
    expect(await within(ready).findByText('F-0142')).toBeInTheDocument()
    expect(within(ready).getByText('Готово')).toBeInTheDocument()
    expect(within(screen.getByRole('region', { name: /Даярдалууда/ })).getByText('F-0141')).toBeInTheDocument()
    expect(vi.mocked(useStomp).mock.calls[0][0]).toBe('/topic/board')
  })

  it('пустое «Готово» подсказывает гостю, где появится номер', async () => {
    mockFetch({ 'GET /order/api/board': { preparing: [], ready: [] } })
    renderWithProviders(<BoardPage />)
    const ready = await screen.findByRole('region', { name: /^Даяр Готово/ })
    expect(await within(ready).findByText(/Здесь появится номер вашего заказа/)).toBeInTheDocument()
  })
})

describe('useFreshReady', () => {
  afterEach(() => vi.useRealTimers())
  const item = (n: string) => ({ orderNumber: n, ...venue })

  it('два номера подряд: у каждого свои 10 с, подсветка не залипает', () => {
    vi.useFakeTimers()
    const { result, rerender } = renderHook(({ ready }) => useFreshReady(ready), { initialProps: { ready: [item('F-0001')] } })
    expect(result.current.size).toBe(0) // первая загрузка не подсвечивается
    rerender({ ready: [item('F-0001'), item('F-0002')] })
    expect([...result.current]).toEqual(['F-0002:1'])
    act(() => vi.advanceTimersByTime(5000))
    rerender({ ready: [item('F-0001'), item('F-0002'), item('F-0003')] })
    expect([...result.current].sort()).toEqual(['F-0002:1', 'F-0003:1'])
    act(() => vi.advanceTimersByTime(6000))
    expect([...result.current]).toEqual(['F-0003:1'])
    act(() => vi.advanceTimersByTime(5000))
    expect(result.current.size).toBe(0)
  })
})

describe('BoardPage: ошибка', () => {
  afterEach(() => vi.unstubAllGlobals())
  it('без данных — сообщение об ошибке', async () => {
    mockFetch({})
    renderWithProviders(<BoardPage />)
    expect(await screen.findByRole('alert')).toBeInTheDocument()
  })
})
