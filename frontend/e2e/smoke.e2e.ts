import { expect, test, type Page } from '@playwright/test'

// Smoke текущих экранов (AT-12a): главная → меню точки → блюдо → корзина. Бэкенд мокается.
// Сценарий С1 «от QR до Подано» — AT-15b.

const venue = { id: 1, slug: 'kese', name: { kg: 'KESE Чайканасы', ru: 'KESE Чайкана' }, isPaused: false, isOpenNow: true, sortOrder: 1, ratingAvg: 4.8, ratingCount: 1, hours: [] }

const menu = {
  venue,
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

async function mockBackend(page: Page) {
  // Всё, что не замокано явно, — 404, чтобы тест не ходил в настоящий бэкенд
  await page.route((url) => /^\/(core|order)\//.test(url.pathname), (route) => route.fulfill({ status: 404, json: { type: 'about:blank', title: 'Not Found', status: 404 } }))
  await page.route('**/core/api/venues', (route) => route.fulfill({ json: [venue] }))
  await page.route('**/core/api/venues/kese/menu', (route) => route.fulfill({ json: menu }))
}

test('главная → меню → блюдо с обязательным вариантом → корзина', async ({ page }) => {
  await mockBackend(page)
  await page.goto('/')

  await expect(page.getByRole('heading', { name: 'Что закажем сегодня?' })).toBeVisible()
  await page.getByRole('link', { name: 'KESE Чайкана' }).click()

  await expect(page).toHaveURL(/\/v\/kese$/)
  await expect(page.getByRole('heading', { name: 'KESE Чайкана' })).toBeVisible()
  await expect(page.getByRole('button', { name: /Лагман/ })).toBeDisabled()

  await page.getByRole('button', { name: /Плов ташкентский/ }).click()
  const add = page.getByRole('button', { name: /В корзину/ })
  await expect(add).toBeDisabled()
  await page.getByLabel(/Большая/).check()
  await expect(add).toHaveText(/450 сом/)
  await add.click()

  await expect(page.getByRole('dialog')).toBeHidden()
  await expect(page.getByTestId('cart-total')).toHaveText(/450 сом/)
})

test('переключение языка на KG', async ({ page }) => {
  await mockBackend(page)
  await page.goto('/v/kese')
  await page.getByRole('button', { name: 'KG' }).click()
  await expect(page.getByRole('heading', { name: 'KESE Чайканасы' })).toBeVisible()
})
