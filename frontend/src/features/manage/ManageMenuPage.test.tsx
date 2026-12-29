import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import i18n from '../../i18n'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { ManageMenuPage } from './ManageMenuPage'
import { StopListPage } from './StopListPage'

const categories = [{ id: 10, venueId: 2, name: { kg: 'Пицца', ru: 'Пицца' }, station: 'PIZZA', sortOrder: 1 }]
const dish = (id: number, ru: string, extra = {}) => ({
  id, venueId: 2, categoryId: 10, name: { kg: ru, ru }, description: null, imageUrl: null, price: '590.00', weight: null, prepMinutes: 15,
  tags: [], available: true, availableFrom: null, availableTo: null, version: 3, modifierGroups: [], ...extra,
})
const dishes = [dish(201, 'Пепперони'), dish(211, 'Кола', { available: false })]
const page = (path: string) => renderWithProviders(<Routes><Route path="/manage/menu/*" element={<ManageMenuPage />} /></Routes>, path)

describe('ManageMenuPage (AT-13b)', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    loginAs({ role: 'VENUE_MANAGER', sub: '5', venueId: 2 })
  })
  afterEach(() => vi.unstubAllGlobals())

  it('категория: цех и порядок уходят в теле', async () => {
    const fetchMock = mockFetch({ 'GET /core/api/manage/categories': categories, 'POST /core/api/manage/categories': categories[0] })
    const user = userEvent.setup()
    page('/manage/menu/categories')
    // «Пицца» — и название, и цех
    expect(await screen.findAllByText('Пицца')).toHaveLength(2)
    await user.click(screen.getByRole('button', { name: 'Добавить' }))
    const form = screen.getByRole('form', { name: 'Добавить' })
    await user.type(within(form).getByLabelText('Название KG'), 'Суусундуктар')
    await user.type(within(form).getByLabelText('Название RU'), 'Напитки')
    await user.selectOptions(within(form).getByLabelText('Цех'), '')
    await user.click(within(form).getByRole('button', { name: 'Сохранить' }))
    expect(bodyOf(fetchMock, 'POST /core/api/manage/categories')).toEqual({ name: { kg: 'Суусундуктар', ru: 'Напитки' }, station: null, sortOrder: 0 })
  })

  it('блюдо: PUT с version, теги списком, пустое окно — null; стоп-лист одной кнопкой', async () => {
    const fetchMock = mockFetch({
      'GET /core/api/manage/dishes': dishes,
      'GET /core/api/manage/categories': categories,
      'PUT /core/api/manage/dishes/201': dishes[0],
      'PATCH /core/api/manage/dishes/211/availability': { ...dishes[1], available: true },
    })
    const user = userEvent.setup()
    page('/manage/menu/dishes')
    const row = (await screen.findByText('Пепперони')).closest('tr')!
    await user.click(within(row).getByRole('button', { name: 'Изменить' }))
    const form = screen.getByRole('form', { name: 'Изменить' })
    await user.type(within(form).getByLabelText('Состав KG'), 'Сүт')
    await user.type(within(form).getByLabelText('Состав RU'), 'Молоко')
    await user.type(within(form).getByLabelText(/Аллергены/), ' молоко, , сыр')
    await user.click(within(form).getByLabelText('Новинка'))
    await user.click(within(form).getByLabelText('Рекомендуем'))
    await user.type(within(form).getByLabelText('Теги (через запятую)'), 'spicy, , hot')
    await user.click(within(form).getByRole('button', { name: 'Сохранить' }))
    expect(bodyOf(fetchMock, 'PUT /core/api/manage/dishes/201')).toMatchObject({
      ingredients: { kg: 'Сүт', ru: 'Молоко' }, allergens: ['молоко', 'сыр'], isNew: true, isRecommended: true,
      categoryId: 10, price: '590.00', tags: ['spicy', 'hot'], description: null, weight: null, availableFrom: null, availableTo: null, version: 3,
    })

    const cola = screen.getByText('Кола').closest('tr')!
    expect(within(cola).getByText('на стопе')).toBeInTheDocument()
    await user.click(within(cola).getByRole('button', { name: 'Вернуть в продажу: Кола' }))
    expect(bodyOf(fetchMock, 'PATCH /core/api/manage/dishes/211/availability')).toEqual({ available: true })
  })

  it('комбо: слоты с блюдами своей точки', async () => {
    const fetchMock = mockFetch({
      'GET /core/api/manage/combos': [],
      'GET /core/api/manage/dishes': dishes,
      'POST /core/api/manage/combos': { id: 1 },
    })
    const user = userEvent.setup()
    page('/manage/menu/combos')
    await user.click(await screen.findByRole('button', { name: 'Добавить' }))
    const form = screen.getByRole('form', { name: 'Добавить' })
    const [nameKg] = within(form).getAllByLabelText('Название KG')
    await user.type(nameKg, 'Түшкү')
    await user.type(within(form).getAllByLabelText('Название RU')[0], 'Обед')
    await user.type(within(form).getByLabelText('Цена, сом'), '700')
    await user.type(within(form).getByLabelText('С'), '12:00')
    await user.type(within(form).getByLabelText('До'), '15:00')
    await user.type(within(form).getByLabelText('Название слота KG'), 'Пицца')
    await user.type(within(form).getByLabelText('Название слота RU'), 'Пицца')
    await user.click(within(form).getByLabelText('Пепперони'))
    await user.click(within(form).getByRole('button', { name: 'Сохранить' }))
    expect(bodyOf(fetchMock, 'POST /core/api/manage/combos')).toEqual({
      name: { kg: 'Түшкү', ru: 'Обед' }, price: '700', activeFrom: '12:00', activeTo: '15:00', imageUrl: null,
      slots: [{ name: { kg: 'Пицца', ru: 'Пицца' }, sortOrder: 0, dishIds: [201] }],
    })
  })
})

describe('StopListPage (AT-13b)', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    loginAs({ role: 'COOK', sub: '8', venueId: 2 })
  })
  afterEach(() => vi.unstubAllGlobals())

  it('повар ставит блюдо и вариант на стоп по меню своей точки', async () => {
    const withSize = dish(201, 'Пепперони', { modifierGroups: [{ id: 5, dishId: 201, name: { kg: 'Өлчөм', ru: 'Размер' }, type: 'SINGLE', minSelect: 1, maxSelect: 1, required: true, sortOrder: 0,
      options: [{ id: 51, groupId: 5, name: { kg: '40 см', ru: '40 см' }, priceDelta: '200.00', available: true, sortOrder: 0 }] }] })
    const fetchMock = mockFetch({
      'GET /core/api/venues': [{ id: 1, slug: 'kese' }, { id: 2, slug: 'tez-tez' }],
      'GET /core/api/venues/tez-tez/menu': { venue: { id: 2 }, categories: [{ ...categories[0], dishes: [withSize] }], combos: [] },
      'PATCH /core/api/manage/dishes/201/availability': {},
      'PATCH /core/api/manage/modifier-options/51/availability': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<StopListPage />, '/stop-list')
    await user.click(await screen.findByRole('button', { name: 'Поставить на стоп: Пепперони' }))
    await user.click(screen.getByRole('button', { name: 'Поставить на стоп: 40 см' }))
    expect(bodyOf(fetchMock, 'PATCH /core/api/manage/dishes/201/availability')).toEqual({ available: false })
    expect(bodyOf(fetchMock, 'PATCH /core/api/manage/modifier-options/51/availability')).toEqual({ available: false })
  })
  it('что на стопе — сверху, возвращается одной кнопкой; поиск сужает список', async () => {
    const fetchMock = mockFetch({
      'GET /core/api/venues': [{ id: 1, slug: 'kese' }, { id: 2, slug: 'tez-tez' }],
      'GET /core/api/venues/tez-tez/menu': { venue: { id: 2 }, categories: [{ ...categories[0], dishes: [dish(201, 'Пепперони', { available: false }), dish(202, 'Маргарита')] }], combos: [] },
      'PATCH /core/api/manage/dishes/201/availability': {},
    })
    const user = userEvent.setup()
    renderWithProviders(<StopListPage />, '/stop-list')
    const now = await screen.findByRole('region', { name: 'Сейчас на стопе · 1' })
    await user.click(within(now).getByRole('button', { name: /Пепперони/ }))
    expect(bodyOf(fetchMock, 'PATCH /core/api/manage/dishes/201/availability')).toEqual({ available: true })
    await user.type(screen.getByRole('searchbox', { name: 'Найти блюдо' }), 'марг')
    expect(screen.getByText('Маргарита')).toBeInTheDocument()
    expect(screen.getAllByText('Пепперони')).toHaveLength(1) // осталась только строка в «Сейчас на стопе»
  })
})
