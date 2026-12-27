import { expect, test, type Page } from '@playwright/test'

// Экраны гостя AT-12b на 375 px: без горизонтальной прокрутки, путь QR → корзина → оформление → оплата → статус. Бэкенд мокается.

const hours = [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, openTime: '00:00', closeTime: '24:00' }))
const venues = [
  { id: 1, slug: 'kese', name: { kg: 'KESE Чайканасы', ru: 'KESE Чайкана' }, description: { kg: 'Палоо, манты', ru: 'Плов, манты, бешбармак' }, isPaused: false, isOpenNow: true, sortOrder: 1, ratingAvg: 4.8, ratingCount: 10, hours },
  { id: 2, slug: 'tez', name: { kg: 'TEZ TEZ PIZZA', ru: 'TEZ TEZ PIZZA' }, isPaused: true, isOpenNow: false, sortOrder: 2, ratingAvg: 0, ratingCount: 0, hours },
]
const table = { id: 7, number: '1-07', capacity: 4, hall: { id: 1, name: { kg: '1-кабат', ru: '1 этаж' }, floor: 1, bookable: false } }
const item = { id: null, dishId: 101, name: { kg: 'Ташкент палоосу', ru: 'Плов ташкентский' }, unitPrice: '350.00', qty: 2, lineTotal: '700.00', modifiers: [] }
const quote = { venues: [{ venueId: 1, venueName: venues[0].name, items: [item], subtotal: '700.00' }], subtotal: '700.00', discount: '0.00', pointsUsed: '0.00', deliveryFee: '0.00', total: '700.00', errors: [] }
const order = (paymentStatus: string, status: string, voStatus: string) => ({
  id: 1, number: 'F-0142', publicToken: 'tok-1234567890abcdefghij', type: 'DINE_IN', status, paymentMethod: 'ONLINE', paymentStatus, paymentId: 9001,
  phone: '+996 *** ** 56', tableNumber: '1-07', serveToTable: true, subtotal: '700.00', discount: '0.00', pointsUsed: '0.00', deliveryFee: '0.00', total: '700.00', lang: 'ru',
  createdAt: '2026-12-24T12:00:00+06:00', venueOrders: [{ id: 1, venueId: 1, venueName: venues[0].name, status: voStatus, etaMinutes: 12, subtotal: '700.00', items: [item] }],
})
const payment = { id: 9001, provider: 'TRAINING_BANK', amount: '700.00', status: 'PENDING', bankPaymentId: 'kY3vQ8nR2mT6wB1xC4zD7e', createdAt: '2026-12-24T12:00:00+06:00' }

async function mockBackend(page: Page) {
  await page.route((url) => /^\/(core|order)\//.test(url.pathname), (route) => route.fulfill({ status: 404, json: { type: 'about:blank', title: 'Not Found', status: 404 } }))
  await page.route('**/core/api/venues', (route) => route.fulfill({ json: venues }))
  await page.route('**/core/api/tables/qr-7', (route) => route.fulfill({ json: table }))
  await page.route('**/order/api/orders/quote', (route) => route.fulfill({ json: quote }))
  // сценарий С1-QR (ТЗ v1.0 §8): самостоятельный заказ за столом — только при включённом флаге владельца
  await page.route('**/order/api/config', (route) => route.fulfill({ json: { guestQrOrdering: true } }))
  await page.route('**/order/api/orders', (route) => route.fulfill({ status: 201, json: order('PENDING', 'AWAITING_PAYMENT', 'AWAITING_PAYMENT') }))
  await page.route('**/order/api/payments/9001?token=*', (route) => route.fulfill({ json: payment }))
  await page.route('**/order/api/orders/tok-1234567890abcdefghij', (route) => route.fulfill({ json: order('PAID', 'ACTIVE', 'COOKING') }))
}

async function expectNoHorizontalScroll(page: Page) {
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)
  expect(overflow).toBeLessThanOrEqual(0)
}

test.use({ viewport: { width: 375, height: 812 } })

test('QR → главная → корзина → оформление → оплата → статус, 375 px без горизонтальной прокрутки', async ({ page }) => {
  await mockBackend(page)
  await page.goto('/t/qr-7')
  await expect(page.getByRole('heading', { name: '1-07' })).toBeVisible()
  await expectNoHorizontalScroll(page)
  await page.getByRole('link', { name: 'Открыть меню' }).click()

  await expect(page.getByRole('heading', { name: 'Что закажем сегодня?' })).toBeVisible()
  await expect(page.getByText('Стол 1-07 · 1 этаж')).toBeVisible()
  await expectNoHorizontalScroll(page)
  await page.getByRole('button', { name: 'Открыть меню' }).click()
  await expect(page.getByRole('dialog', { name: 'Меню' })).toBeVisible()
  await expectNoHorizontalScroll(page)
  await page.keyboard.press('Escape')

  // корзина из меню (экран меню — AT-12a/BK-06): кладём позицию прямо в localStorage
  await page.evaluate(() => localStorage.setItem('fc-cart', JSON.stringify({ state: { lines: [{ key: '101:', venueSlug: 'kese', dishId: 101, name: { kg: 'Ташкент палоосу', ru: 'Плов ташкентский' }, optionIds: [], optionNames: [], unitCents: 35000, qty: 2 }] }, version: 0 })))
  await page.goto('/cart')
  await expect(page.getByTestId('cart-total')).toHaveText('700 сом')
  await expectNoHorizontalScroll(page)
  await page.getByRole('link', { name: 'Оформить · 700 сом' }).click()

  await expect(page.getByRole('heading', { name: 'Оформление' })).toBeVisible()
  await expectNoHorizontalScroll(page)
  for (const type of ['С собой', 'Ко времени', 'Доставка', 'За столом']) {
    await page.getByText(type, { exact: true }).click()
    await expectNoHorizontalScroll(page)
  }
  await page.getByLabel('Имя').fill('Айбек')
  await page.getByRole('textbox', { name: 'Телефон' }).fill('555123456')
  const pay = page.getByRole('button', { name: 'Оплатить · 700 сом' })
  await expect(pay).toBeDisabled()
  await page.getByRole('checkbox', { name: /согласен/ }).check()
  await pay.click()

  await expect(page.getByRole('heading', { name: '700 сом' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Открыть в банке' })).toBeVisible()
  await expectNoHorizontalScroll(page)

  await page.goto('/o/tok-1234567890abcdefghij')
  await expect(page.getByRole('heading', { name: 'F-0142' })).toBeVisible()
  await expect(page.getByText('Готовится · ~12 мин')).toBeVisible()
  await expectNoHorizontalScroll(page)

  for (const path of ['/login', '/register', '/me', '/privacy', '/bank/pay/kY3vQ8nR2mT6wB1xC4zD7e']) {
    await page.goto(path)
    await expectNoHorizontalScroll(page)
  }
})
