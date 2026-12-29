import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter, Route, Routes } from 'react-router'
import i18n from '../../i18n'
import { useCart } from '../../stores/cart'
import { useTable } from '../../stores/table'
import { TableBadge } from '../guest/TableBadge'
import { MenuPage } from './MenuPage'

const menu = {
  venue: { id: 1, slug: 'kese', name: { kg: 'KESE Чайканасы', ru: 'KESE Чайкана' }, isPaused: false, isOpenNow: true, sortOrder: 1, ratingAvg: 4.8, ratingCount: 1, hours: [] },
  categories: [{
    id: 10, venueId: 1, name: { kg: 'Ысык тамактар', ru: 'Горячие блюда' }, station: 'HOT', sortOrder: 1,
    dishes: [
      {
        id: 101, venueId: 1, categoryId: 10, name: { kg: 'Ташкент палоосу', ru: 'Плов ташкентский' }, price: '350.00', weight: '350 г',
        prepMinutes: 10, tags: [], available: true, version: 1,
        modifierGroups: [{
          id: 1, dishId: 101, name: { kg: 'Өлчөм', ru: 'Порция' }, type: 'SINGLE', minSelect: 1, maxSelect: 1, required: true, sortOrder: 1,
          options: [
            { id: 11, groupId: 1, name: { kg: 'Кадимки', ru: 'Обычная' }, priceDelta: '0.00', available: true, sortOrder: 1 },
            { id: 12, groupId: 1, name: { kg: 'Чоң', ru: 'Большая' }, priceDelta: '100.00', available: true, sortOrder: 2 },
          ],
        }],
      },
      { id: 102, venueId: 1, categoryId: 10, name: { kg: 'Лагман', ru: 'Лагман' }, price: '320.00', prepMinutes: 12, tags: [], available: false, version: 1, modifierGroups: [] },
    ],
  }],
  combos: [],
}

function renderMenu() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={['/v/kese']}>
        <Routes><Route path="/v/:slug" element={<><TableBadge /><MenuPage /></>} /></Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('MenuPage (эталон)', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    useTable.getState().clearTable()
    useCart.getState().clear()
  })
  afterEach(() => vi.unstubAllGlobals())

  it('за столом доступен только просмотр, после выхода можно заказать', async () => {
    useTable.getState().setTable({ qrToken: 'qr-7', number: '1-07', hallName: { kg: '', ru: '1 этаж' } })
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify(menu))))
    renderMenu()
    expect(screen.getByText('Заказ примет официант')).toBeInTheDocument()
    await userEvent.click(await screen.findByRole('button', { name: /Плов ташкентский/ }))
    expect(screen.queryByRole('button', { name: /В корзину/ })).not.toBeInTheDocument()
    await userEvent.keyboard('{Escape}')
    await userEvent.click(screen.getByRole('button', { name: /Я не за столом/ }))
    await userEvent.click(screen.getByRole('button', { name: 'Да, я не за столом' }))
    await userEvent.click(screen.getByRole('button', { name: /Плов ташкентский/ }))
    expect(screen.getByRole('button', { name: /В корзину/ })).toBeInTheDocument()
  })

  it('показывает меню, блюдо в стоп-листе недоступно, обязательный вариант → в корзину с надбавкой', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify(menu), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)
    const user = userEvent.setup()
    renderMenu()

    expect(await screen.findByRole('heading', { name: 'KESE Чайкана' })).toBeInTheDocument()
    expect(fetchMock.mock.calls[0][0]).toBe('/core/api/venues/kese/menu')
    expect(screen.getByRole('button', { name: /Лагман/ })).toBeDisabled()

    await user.click(screen.getByRole('button', { name: /Плов ташкентский/ }))
    const add = screen.getByRole('button', { name: /В корзину/ })
    expect(add).toBeDisabled()
    await user.click(screen.getByLabelText(/Большая/))
    expect(add).toHaveTextContent('450 сом')
    await user.click(add)

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(screen.getByTestId('cart-total')).toHaveTextContent('450 сом')
  })

  it('комбо (AT-14a): выбор блюда в каждом слоте и его варианта → строка комбо в корзине', async () => {
    const tea = { id: 103, venueId: 1, categoryId: 10, name: { kg: 'Чай', ru: 'Чай' }, price: '80.00', prepMinutes: 3, tags: [], available: true, version: 1, modifierGroups: [] }
    const withCombo = {
      ...menu,
      categories: [{ ...menu.categories[0], dishes: [...menu.categories[0].dishes, tea] }],
      combos: [{
        id: 7, venueId: 1, name: { kg: 'Түшкү', ru: 'Обед' }, price: '400.00', slots: [
          { id: 1, name: { kg: 'Тамак', ru: 'Блюдо' }, sortOrder: 0, dishIds: [101] },
          { id: 2, name: { kg: 'Суусундук', ru: 'Напиток' }, sortOrder: 1, dishIds: [103] },
        ],
      }],
    }
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify(withCombo), { status: 200 })))
    const user = userEvent.setup()
    useTable.getState().setTable({ qrToken: 'qr-7', number: '1-07', hallName: { kg: '', ru: '1 этаж' } })
    renderMenu()

    await user.click(await screen.findByRole('button', { name: /Обед.*Блюдо \+ Напиток/ }))
    expect(screen.queryByRole('button', { name: /В корзину/ })).not.toBeInTheDocument()
    await user.keyboard('{Escape}')
    await user.click(screen.getByRole('button', { name: 'Я не за столом' }))
    await user.click(screen.getByRole('button', { name: 'Да, я не за столом' }))
    await user.click(screen.getByRole('button', { name: /Обед/ }))
    const add = screen.getByRole('button', { name: /В корзину/ })
    // в слоте одно блюдо — выбрано сразу, но у плова обязательная порция
    expect(add).toBeDisabled()
    await user.click(screen.getByLabelText(/Большая/))
    expect(add).toHaveTextContent('500 сом')
    await user.click(add)

    const line = useCart.getState().lines[0]
    expect(line).toMatchObject({ comboId: 7, dishId: 101, unitCents: 50000, comboItems: [{ dishId: 101, optionIds: [12] }, { dishId: 103, optionIds: [] }] })
    expect(line.name.ru).toBe('Обед')
  })

  it('поиск по меню: находит блюдо на любом языке, по разделу и честно говорит, что ничего нет', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify(menu), { status: 200 })))
    const user = userEvent.setup()
    renderMenu()
    const search = await screen.findByRole('searchbox', { name: 'Найти блюдо' })

    await user.type(search, 'палоо')
    expect(screen.getByRole('button', { name: /Плов ташкентский/ })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Лагман/ })).not.toBeInTheDocument()

    await user.clear(search)
    await user.type(search, 'горячие')
    expect(screen.getByRole('button', { name: /Лагман/ })).toBeInTheDocument()

    await user.clear(search)
    await user.type(search, 'суши')
    expect(screen.getByText('Ничего не нашлось по запросу «суши»')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Очистить поиск' }))
    expect(screen.getByRole('button', { name: /Плов ташкентский/ })).toBeInTheDocument()
  })

  it('корзина сбоку (компьютер): позиции, количество и переход в корзину', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify(menu), { status: 200 })))
    useCart.getState().add({ venueSlug: 'kese', dishId: 101, name: { kg: 'Ташкент палоосу', ru: 'Плов ташкентский' }, optionIds: [12], optionNames: [{ kg: 'Чоң', ru: 'Большая' }], unitCents: 45000 })
    const user = userEvent.setup()
    renderMenu()
    // на телефоне есть ещё полоса корзины внизу (тоже «Корзина»), в jsdom видны обе — берём боковую по заголовку
    const side = (await screen.findByRole('heading', { name: 'Корзина', level: 2 })).closest('aside')!
    expect(side).toHaveTextContent('Большая')
    await user.click(screen.getByRole('button', { name: 'Добавить ещё: Плов ташкентский' }))
    expect(useCart.getState().lines[0].qty).toBe(2)
    expect(side).toHaveTextContent('900 сом')
    await user.click(screen.getByRole('button', { name: 'Убрать одну: Плов ташкентский' }))
    await user.click(screen.getByRole('button', { name: 'Убрать одну: Плов ташкентский' }))
    expect(useCart.getState().lines).toHaveLength(0)
    expect(side).toHaveTextContent('Добавьте блюда — они появятся здесь')
  })

  it('показывает KG-названия при языке kg', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify(menu), { status: 200 })))
    await i18n.changeLanguage('kg')
    renderMenu()
    expect(await screen.findByRole('heading', { name: 'KESE Чайканасы' })).toBeInTheDocument()
  })

  it('ошибку API показывает текстом из ProblemDetail', async () => {
    const problem = { type: '/problems/not-found', title: 'Не найдено', status: 404, detail: 'Точка «kese» не найдена' }
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify(problem), { status: 404 })))
    renderMenu()
    expect(await screen.findByRole('alert')).toHaveTextContent('Точка «kese» не найдена')
  })
})
