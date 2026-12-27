import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { render, screen, fireEvent } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import i18n from '../../../i18n'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../../test/staff'
import { LayoutEditor } from './LayoutEditor'
import { FloorCanvas } from './FloorCanvas'

const url = '/core/api/admin/halls/3/layout'
function open(rows: unknown[] = []) {
  const fetchMock = mockFetch({
    'GET /core/api/admin/tables?hallId=3': rows,
    'GET /core/api/admin/zones': [],
    ['PUT ' + url]: [],
  })
  renderWithProviders(<Routes><Route path="/admin/halls/:id/layout" element={<LayoutEditor />} /></Routes>, '/admin/halls/3/layout')
  return fetchMock
}
beforeEach(async () => {
  await i18n.changeLanguage('ru')
  loginAs({ role: 'ADMIN', sub: '7' })
})
afterEach(() => vi.unstubAllGlobals())

it('новый стол без id, шаг 10 и 50, поворот и сохранение', async () => {
  const user = userEvent.setup()
  const fetchMock = open()
  await user.click(await screen.findByText('Добавить стол'))
  await user.click(screen.getByRole('button', { name: '1' }))
  await user.keyboard('{ArrowRight}{Shift>}{ArrowUp}{/Shift}')
  await user.click(screen.getByText('Повернуть на 15°'))
  await user.click(screen.getByText('Сохранить'))
  expect(await screen.findByText('План сохранён')).toBeInTheDocument()
  expect(bodyOf(fetchMock, 'PUT ' + url)).toEqual({ tables: [
    { table: expect.objectContaining({ hallId: 3, number: '1', x: 510, y: 450, rotation: 15 }) },
  ] })
})

it('табличный режим сохраняет версию, при 409 видны причина и черновик', async () => {
  const user = userEvent.setup()
  const fetchMock = open([{ id: 4, version: 2, active: true, number: '7', hallId: 3, capacity: 4, qrToken: 'secret', demo: true }])
  await user.click(await screen.findByText('Таблица'))
  expect(screen.getByRole('table')).toHaveTextContent('DEMO')
  await user.click(screen.getByText('Убрать с плана'))
  fetchMock.mockResolvedValueOnce(new Response(JSON.stringify({ status: 409, title: 'Конфликт', detail: 'У стола 7 есть брони на завтра' }), { status: 409 }))
  await user.click(screen.getByText('Сохранить'))
  expect(await screen.findByRole('alert')).toHaveTextContent('У стола 7 есть брони на завтра')
  expect(bodyOf(fetchMock, 'PUT ' + url)).toEqual({ tables: [
    { id: 4, version: 2, table: { active: false, number: '7', hallId: 3, capacity: 4, demo: true } },
  ] })
})

it('просмотр показывает подпись и цвет без перемещения', () => {
  const move = vi.fn()
  render(<FloorCanvas readOnly tables={[{ number: '5' }]} label={row => row.number + ' · занят'} color={() => 'red'} onMove={move} />)
  const text = screen.getByText('5 · занят')
  expect(text.parentElement?.style.backgroundColor).toBe('red')
  expect(screen.queryByRole('button')).toBeNull()
  fireEvent.keyDown(text, { key: 'ArrowLeft' })
  fireEvent.pointerDown(text)
  fireEvent.pointerMove(text)
  expect(move).not.toHaveBeenCalled()
})

it('перетаскивание учитывает масштаб и ограничивает координаты', () => {
  const move = vi.fn()
  render(<FloorCanvas readOnly={false} tables={[{ number: '9', x: 900, y: 100 }]} zoom={2} onMove={move} />)
  const button = screen.getByRole('button')
  button.setPointerCapture = vi.fn()
  vi.spyOn(button.parentElement!, 'getBoundingClientRect').mockReturnValue(new DOMRect(0, 0, 2000, 2000))
  fireEvent.pointerDown(button, { pointerId: 3, isPrimary: true, button: 0, clientX: 10, clientY: 100 })
  fireEvent.pointerMove(button, { pointerId: 3, clientX: 310, clientY: 40 })
  expect(move).toHaveBeenCalledWith(0, 1000, 70)
})
