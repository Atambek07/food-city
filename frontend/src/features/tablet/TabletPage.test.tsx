import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { act, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import i18n from '../../i18n'
import { mockFetch, renderWithProviders } from '../../test/staff'
import { TabletPage } from './TabletPage'

const venue = { id: 1, slug: 'kese', name: { ru: 'Кесе', kg: 'Кесе' }, isOpenNow: true }
const tea = { id: 2, categoryId: 20, name: { ru: 'Чай', kg: 'Чай' }, available: false, price: '50.00', prepMinutes: 3, allergens: [], modifierGroups: [] }

function showMenu() {
  const rice = {
    id: 1, categoryId: 10, name: { ru: 'Плов', kg: 'Палоо' }, price: '350.00', prepMinutes: 12,
    imageUrl: '/files/dishes/rice.jpg', available: true, isNew: true, isRecommended: true,
    description: { ru: 'На огне', kg: 'Отто' }, ingredients: { ru: 'Рис', kg: 'Күрүч' }, allergens: ['Орехи'],
    modifierGroups: [{ id: 3, name: { ru: 'Порция', kg: 'Өлчөм' }, options: [
      { id: 4, name: { ru: 'Большая', kg: 'Чоң' }, priceDelta: '100.00', available: true },
    ] }],
  }
  const fetch = mockFetch({
    'GET /core/api/venues': [venue, { id: 2, slug: 'cafe', name: { ru: 'Кафе', kg: 'Кафе' } }],
    'GET /core/api/venues/kese/menu': { venue, categories: [
      { id: 10, name: { ru: 'Горячее', kg: 'Ысык' }, dishes: [rice] },
      { id: 20, name: { ru: 'Напитки', kg: 'Суусундуктар' }, dishes: [tea] },
    ] },
    'GET /core/api/venues/cafe/menu': { venue, categories: [] },
  })
  renderWithProviders(<TabletPage />)
  return { user: userEvent.setup(), rice, fetch }
}

beforeEach(async () => { await i18n.changeLanguage('ru') })
afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

it('показывает фото, состав, аллергены и варианты без заказа', async () => {
  const { user } = showMenu()
  const card = await screen.findByRole('button', { name: /Плов/ })
  expect(card).toHaveTextContent('350 сом')
  expect(card).toHaveTextContent('12 мин')
  expect(card.querySelector('img')).toHaveAttribute('src', '/core/files/dishes/rice.jpg')
  await user.click(card)
  const dialog = screen.getByRole('dialog')
  for (const text of ['На огне', 'Рис', 'Орехи', 'Порция', 'Большая', '100 сом']) expect(dialog).toHaveTextContent(text)
  expect(within(dialog).getAllByRole('button')).toHaveLength(1)
  expect(screen.queryByRole('link')).toBeNull()
})

it('переключает категории и точки, у снятого блюда нет пустого блока аллергенов', async () => {
  const { user } = showMenu()
  await user.click(await screen.findByText('Напитки'))
  expect(screen.queryByText('Плов')).toBeNull()
  await user.click(screen.getByText('Чай'))
  const dialog = screen.getByRole('dialog')
  expect(dialog).toHaveTextContent('Нет в наличии')
  expect(dialog).not.toHaveTextContent('Аллергены')
  await user.click(within(dialog).getByRole('button'))
  await user.click(screen.getByText('Кафе'))
  expect(await screen.findByText('Блюд не найдено')).toBeVisible()
})

it('ищет без учёта регистра и переключает язык без повторного запроса', async () => {
  const { user, fetch } = showMenu()
  await user.type(await screen.findByRole('searchbox'), 'ПЛо')
  expect(screen.queryByText('Чай')).toBeNull()
  await user.click(screen.getByText('KG'))
  expect(await screen.findByText('Палоо')).toBeVisible()
  expect(fetch).toHaveBeenCalledTimes(2)
})

it('совмещает фильтры и исключает выбранный аллерген', async () => {
  const { user } = showMenu()
  await user.click(await screen.findByText('Новинки'))
  expect(screen.queryByText('Чай')).toBeNull()
  await user.click(screen.getByText('Рекомендуем'))
  expect(screen.getByText('Плов')).toBeVisible()
  await user.selectOptions(screen.getByRole('combobox'), 'Орехи')
  expect(screen.getByText('Блюд не найдено')).toBeVisible()
})

it('при потере сети предупреждает и обновляет открытую карточку при возврате сети', async () => {
  const { user, rice } = showMenu()
  await user.click(await screen.findByText('Плов'))
  const online = vi.spyOn(navigator, 'onLine', 'get')
  online.mockReturnValue(false)
  act(() => { window.dispatchEvent(new Event('offline')) })
  expect(screen.getByText(/Меню могло измениться/)).toBeVisible()
  rice.available = false
  online.mockReturnValue(true)
  act(() => { window.dispatchEvent(new Event('online')) })
  expect(screen.queryByText(/Меню могло измениться/)).toBeNull()
  expect(await within(screen.getByRole('dialog')).findByText('Нет в наличии')).toBeVisible()
})
