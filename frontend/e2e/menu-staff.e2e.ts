import { expect, test, type Page } from '@playwright/test'

// AT-15b: экраны меню AT-13b/AT-14a в браузере (бэкенд мокается через page.route):
// гость заказывает комбо, менеджер собирает комбо в «Меню», повар ставит блюдо на стоп.

const hours = [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, openTime: '00:00', closeTime: '24:00' }))
const venue = { id: 2, slug: 'tez', name: { kg: 'Tez Tez Pizza', ru: 'Tez Tez Pizza' }, isPaused: false, isOpenNow: true, sortOrder: 2, ratingAvg: 0, ratingCount: 0, hours }
const sizes = {
  id: 5, dishId: 201, name: { kg: 'Өлчөм', ru: 'Размер' }, type: 'SINGLE', minSelect: 1, maxSelect: 1, required: true, sortOrder: 0,
  options: [
    { id: 51, groupId: 5, name: { kg: '30 см', ru: '30 см' }, priceDelta: '0.00', available: true, sortOrder: 0 },
    { id: 52, groupId: 5, name: { kg: '40 см', ru: '40 см' }, priceDelta: '200.00', available: true, sortOrder: 1 },
  ],
}
const dish = (id: number, ru: string, price: string, extra = {}) => ({
  id, venueId: 2, categoryId: 10, name: { kg: ru, ru }, description: null, imageUrl: null, price, weight: null, prepMinutes: 15,
  tags: [], available: true, availableFrom: null, availableTo: null, version: 1, modifierGroups: [], ...extra,
})
const pizza = dish(201, 'Пепперони', '590.00', { modifierGroups: [sizes] })
const cola = dish(211, 'Кола', '120.00')
const combo = {
  id: 7, venueId: 2, name: { kg: 'Пицца + суусундук', ru: 'Пицца + напиток' }, price: '700.00', activeFrom: null, activeTo: null, imageUrl: null,
  slots: [{ id: 1, name: { kg: 'Пицца', ru: 'Пицца' }, sortOrder: 0, dishIds: [201] }, { id: 2, name: { kg: 'Суусундук', ru: 'Напиток' }, sortOrder: 1, dishIds: [211] }],
}
const menu = { venue, categories: [{ id: 10, venueId: 2, name: { kg: 'Пицца', ru: 'Пицца' }, station: 'PIZZA', sortOrder: 1, dishes: [pizza, cola] }], combos: [combo] }

/** Неучтённые запросы к API — 404, чтобы тест не ушёл в настоящий бэкенд. */
async function mockBackend(page: Page, routes: Record<string, (body: unknown) => unknown> = {}) {
  await page.route((url) => /^\/(core|order)\//.test(url.pathname), async (route) => {
    const req = route.request()
    const key = `${req.method()} ${new URL(req.url()).pathname}`
    const handler = routes[key]
    if (!handler) return route.fulfill({ status: 404, json: { type: 'about:blank', title: 'нет мока ' + key, status: 404 } })
    const body = req.postData() ? JSON.parse(req.postData()!) : undefined
    return route.fulfill({ status: req.method() === 'POST' ? 201 : 200, json: handler(body) })
  })
}

/** Вход сотрудника без сервера: токен с ролью и точкой в localStorage (как после /staff/login). */
async function loginAs(page: Page, role: string) {
  await page.addInitScript((claims) => {
    const b64 = (o: unknown) => btoa(JSON.stringify(o)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_')
    const jwt = `${b64({ alg: 'HS256' })}.${b64({ ...claims, exp: Math.floor(Date.now() / 1000) + 3600 })}.sig`
    localStorage.setItem('fc-auth', JSON.stringify({ state: { accessToken: jwt, refreshToken: 'r' }, version: 0 }))
  }, { sub: '5', role, venueId: 2 })
}

test('гость: комбо «Пицца + напиток» с размером → строка комбо в корзине', async ({ page }) => {
  await mockBackend(page, { 'GET /core/api/venues': () => [venue], 'GET /core/api/venues/tez/menu': () => menu })
  await page.goto('/v/tez')
  await page.getByRole('button', { name: /Пицца \+ напиток/ }).click()
  const dialog = page.getByRole('dialog', { name: 'Пицца + напиток' })
  const add = dialog.getByRole('button', { name: /В корзину/ })
  await expect(add).toBeDisabled()
  await dialog.getByLabel('40 см').check()
  await expect(add).toHaveText(/900 сом/)
  await add.click()
  await expect(page.getByTestId('cart-total')).toHaveText(/900 сом/)
})

test('менеджер: «Меню» → «Комбо» → новое комбо из блюд своей точки', async ({ page }) => {
  let sent: unknown
  await loginAs(page, 'VENUE_MANAGER')
  await mockBackend(page, {
    'GET /core/api/manage/combos': () => [],
    'GET /core/api/manage/dishes': () => [pizza, cola],
    'POST /core/api/manage/combos': (body) => { sent = body; return combo },
  })
  // блюда для слотов грузятся отдельным запросом — форму открываем, когда они пришли
  const dishesLoaded = page.waitForResponse((r) => r.url().endsWith('/core/api/manage/dishes'))
  await page.goto('/manage/menu/combos')
  await dishesLoaded
  await page.getByRole('button', { name: 'Добавить' }).click()
  const form = page.getByRole('form', { name: 'Добавить' })
  await form.getByLabel('Название KG').first().fill('Пицца + суусундук')
  await form.getByLabel('Название RU').first().fill('Пицца + напиток')
  await form.getByLabel('Цена, сом').fill('700')
  await form.getByLabel('Название слота KG').fill('Пицца')
  await form.getByLabel('Название слота RU').fill('Пицца')
  await form.getByLabel('Пепперони').check()
  // Enter в поле — отправка формы; кнопка внизу длинной формы на мобильном в CI «не стабильна» для click
  await form.getByLabel('Цена, сом').press('Enter')
  await expect(form).toBeHidden()
  expect(sent).toMatchObject({ price: '700', slots: [{ name: { ru: 'Пицца' }, dishIds: [201] }] })
})

test('повар: «Стоп-лист» → кола на стоп', async ({ page }) => {
  let sent: unknown
  await loginAs(page, 'COOK')
  await mockBackend(page, {
    'GET /core/api/venues': () => [venue],
    'GET /core/api/venues/tez/menu': () => menu,
    'PATCH /core/api/manage/dishes/211/availability': (body) => { sent = body; return { ...cola, available: false } },
  })
  await page.goto('/stop-list')
  await page.getByRole('button', { name: 'Поставить на стоп: Кола' }).click()
  await expect.poll(() => sent).toEqual({ available: false })
})
