import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { bishkekParts } from '../../components/bishkekTime'
import i18n from '../../i18n'
import { bodyOf, loginAs, mockFetch, renderWithProviders } from '../../test/staff'
import { AdminPage } from './AdminPage'
import { tableUrl } from './QrDialog'

const venues = [{ id: 1, slug: 'kese', name: { kg: 'KESE Чайканасы', ru: 'KESE Чайкана' }, isPaused: false, isOpenNow: true, sortOrder: 1, ratingAvg: 0, ratingCount: 0, hours: [], logoUrl: '/kese.png' }]
const halls = [{ id: 3, name: { kg: '1-кабат', ru: '1 этаж' }, floor: 1, bookable: true }]
const users = [
  { id: 7, phone: '+996700000001', name: 'Админ', role: 'ADMIN', active: true, lang: 'ru' },
  { id: 8, phone: '+996700000002', name: 'Бакыт', role: 'COOK', venueId: 1, active: true, lang: 'kg' },
]
const page = (path: string) => renderWithProviders(<Routes><Route path="/admin/*" element={<AdminPage />} /></Routes>, path)

describe('AdminPage', () => {
  beforeEach(async () => {
    await i18n.changeLanguage('ru')
    loginAs({ role: 'ADMIN', sub: '7' })
  })
  afterEach(() => vi.unstubAllGlobals())

  it('назначения: выбор зала, официанта, стола и всей зоны', async () => {
    const fetchMock = mockFetch({
      'GET /core/api/admin/halls': [...halls, { id: 4, name: { ru: '2 этаж' } }],
      'GET /core/api/admin/zones': [{ id: 8, hallId: 4, name: { ru: 'Окна' } }],
      'GET /core/api/admin/tables?hallId=3': [],
      'GET /order/api/admin/assignments?hallId=3': [],
      'GET /core/api/admin/tables?hallId=4': ['A', 'B', 'C'].map(number => ({
        number, active: true, hallId: 4, zoneId: number === 'A' ? null : 8,
      })),
      'GET /order/api/admin/assignments?hallId=4': [
        { shiftId: 11, userName: 'Алия', status: 'ON_SHIFT', tables: ['A'] },
        { shiftId: 12, userName: 'Бакыт', status: 'ON_BREAK', tables: [] },
      ],
      'PUT /order/api/admin/assignments/12': undefined,
    })
    const user = userEvent.setup()
    page('/admin/assignments')
    await screen.findByText('В этом зале нет официантов на смене')
    await user.selectOptions(screen.getByLabelText('Зал'), '4')
    await user.click(await screen.findByRole('button', { name: /Бакыт · Перерыв/ }))
    await user.click(screen.getByRole('checkbox', { name: /A.*Алия/ }))
    await user.click(screen.getByRole('button', { name: /Выбрать зону · Окна/ }))
    expect(screen.getAllByRole('checkbox', { checked: true })).toHaveLength(3)
    await user.click(screen.getByRole('button', { name: 'Сохранить' }))
    await screen.findByText('Назначения сохранены')
    expect(bodyOf(fetchMock, 'PUT /order/api/admin/assignments/12')).toEqual({ tables: ['A', 'B', 'C'] })
  })

  it('заказы: фильтры уходят в запрос и сбрасывают страницу, листание страниц', async () => {
    const order = (id: number, number: string) => ({
      id, number, source: 'STAFF', publicToken: `t${id}`, type: 'PICKUP', status: 'ACTIVE', paymentMethod: 'CASH',
      paymentStatus: 'PAID', customerName: 'Айгуль', phone: '+996555700021', serveToTable: false, subtotal: '350.00',
      deliveryFee: '0.00', total: '350.00', lang: 'ru', createdAt: '2027-01-10T06:30:00Z',
      venueOrders: [{ venueName: { kg: 'KESE Чайканасы', ru: 'KESE Чайкана' } }],
    })
    const fetchMock = mockFetch({
      'GET /core/api/admin/venues': venues,
      'GET /order/api/admin/orders?page=0&size=20': { items: [order(2, 'F-0002')], page: 0, totalPages: 2, totalElements: 21 },
      'GET /order/api/admin/orders?page=1&size=20': { items: [order(1, 'F-0001')], page: 1, totalPages: 2, totalElements: 21 },
      'GET /order/api/admin/orders?page=0&size=20&venueId=1&status=ACTIVE': { items: [], page: 0, totalPages: 0, totalElements: 0 },
    })
    const user = userEvent.setup()
    page('/admin/orders')
    const row = (await screen.findByText('F-0002')).closest('tr')!
    expect(within(row).getByText('10.01 12:30')).toBeInTheDocument()
    expect(within(row).getByText('KESE Чайкана')).toBeInTheDocument()
    expect(within(row).getByText('С собой · Персонал')).toBeInTheDocument()
    expect(screen.getByText('Страница 1 из 2 · найдено 21')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Дальше' }))
    await screen.findByText('F-0001')
    await user.selectOptions(screen.getByLabelText('Точка'), '1')
    await user.selectOptions(screen.getByLabelText('Статус'), 'ACTIVE')
    await screen.findByText('Заказов по этим условиям нет')
    // неполный телефон не уходит на сервер
    await user.type(screen.getByLabelText('Телефон (последние цифры)'), '12')
    expect(fetchMock.mock.calls.map(([url]) => String(url)).filter((u) => u.includes('phone'))).toEqual([])
  })

  it('сотрудники: «это вы» без удаления, новый официант с залом', async () => {
    const fetchMock = mockFetch({
      'GET /core/api/admin/users': users,
      'GET /core/api/admin/venues': venues,
      'GET /core/api/admin/halls': halls,
      'POST /core/api/admin/users': { ...users[1], id: 9 },
    })
    const user = userEvent.setup()
    page('/admin/users')
    const self = (await screen.findByText('это вы')).closest('tr')!
    expect(within(self).queryByRole('button', { name: 'Удалить' })).not.toBeInTheDocument()
    expect(await screen.findByText('KESE Чайкана')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Добавить' }))
    const form = screen.getByRole('form', { name: 'Добавить' })
    await user.type(within(form).getByLabelText('Имя'), 'Нурлан')
    await user.type(within(form).getByLabelText('Телефон'), '700000003')
    await user.type(within(form).getByLabelText('Пароль'), 'secret123')
    await user.selectOptions(within(form).getByLabelText('Роль'), 'WAITER')
    await user.selectOptions(within(form).getByLabelText('Зал'), '3')
    await user.click(within(form).getByRole('button', { name: 'Сохранить' }))
    expect(bodyOf(fetchMock, 'POST /core/api/admin/users')).toEqual({
      name: 'Нурлан', phone: '+996700000003', email: null, password: 'secret123', role: 'WAITER', venueId: null, hallId: 3, active: true, lang: 'ru',
    })
  })

  it('точки: изменение сохраняет поля, которых нет в форме (PUT целиком)', async () => {
    const fetchMock = mockFetch({ 'GET /core/api/admin/venues': venues, 'PUT /core/api/admin/venues/1': venues[0] })
    const user = userEvent.setup()
    page('/admin/venues')
    await user.click(await screen.findByRole('button', { name: 'Изменить' }))
    await user.click(screen.getByLabelText('Временно закрыто'))
    await user.click(screen.getByRole('button', { name: 'Сохранить' }))
    expect(bodyOf(fetchMock, 'PUT /core/api/admin/venues/1')).toMatchObject({ slug: 'kese', isPaused: true, logoUrl: '/kese.png' })
  })

  it('зоны: столы зоны номерами, новая зона; у стола — выбор зоны своего зала', async () => {
    const zone = { id: 5, hallId: 3, name: { kg: 'Юрта', ru: 'Юрта' }, capacity: 14, tableIds: [11] }
    const tables = [{ id: 11, hallId: 3, number: '1-07', capacity: 6, bookable: true, zoneId: 5, active: true, qrToken: 'q' }]
    const fetchMock = mockFetch({
      'GET /core/api/admin/zones': [zone],
      'GET /core/api/admin/halls': [...halls, { id: 4, name: { kg: '2-кабат', ru: '2 этаж' }, floor: 2, bookable: true }],
      'GET /core/api/admin/tables': tables,
      'POST /core/api/admin/zones': { ...zone, id: 6 },
      'PUT /core/api/admin/tables/11': tables[0],
    })
    const user = userEvent.setup()
    page('/admin/zones')
    const row = (await screen.findByText('Юрта')).closest('tr')!
    expect(await within(row).findByText('1-07')).toBeInTheDocument()
    expect(within(row).getByText('1 этаж')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Добавить' }))
    const form = screen.getByRole('form', { name: 'Добавить' })
    await user.selectOptions(within(form).getByLabelText('Зал'), '3')
    await user.type(within(form).getByLabelText('Название KG'), 'Терраса')
    await user.type(within(form).getByLabelText('Название RU'), 'Терраса')
    await user.click(within(form).getByRole('button', { name: 'Сохранить' }))
    expect(bodyOf(fetchMock, 'POST /core/api/admin/zones')).toEqual({ hallId: 3, name: { kg: 'Терраса', ru: 'Терраса' }, capacity: 10 })

    await user.click(screen.getByRole('link', { name: 'Столы' }))
    await user.click(await screen.findByRole('button', { name: 'Изменить' }))
    const tableForm = screen.getByRole('form', { name: 'Изменить' })
    expect(within(tableForm).getByLabelText('Зона')).toHaveValue('5')
    // другой зал — зона прежнего зала не годится
    await user.selectOptions(within(tableForm).getByLabelText('Зал'), '4')
    expect(within(tableForm).getByLabelText('Зона')).toHaveValue('')
    await user.click(within(tableForm).getByRole('button', { name: 'Сохранить' }))
    expect(bodyOf(fetchMock, 'PUT /core/api/admin/tables/11')).toMatchObject({ hallId: 4, zoneId: null })
  })

  it('столы: «Все QR (PDF)» скачивает PDF выбранного зала', async () => {
    const fetchMock = mockFetch({
      'GET /core/api/admin/tables': [],
      'GET /core/api/admin/tables?hallId=3': [],
      'GET /core/api/admin/halls': halls,
      'GET /core/api/admin/zones': [],
      'GET /core/api/admin/tables/qr.pdf?hallId=3': {},
    })
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: vi.fn(() => 'blob:qr'), revokeObjectURL: vi.fn() }))
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    const user = userEvent.setup()
    page('/admin/tables')
    await screen.findByRole('option', { name: '1 этаж' })
    await user.selectOptions(screen.getByLabelText('Зал'), '3')
    await user.click(screen.getByRole('button', { name: 'Все QR (PDF)' }))
    await vi.waitFor(() => expect(click).toHaveBeenCalled())
    expect(fetchMock.mock.calls.some(([url]) => url === '/core/api/admin/tables/qr.pdf?hallId=3')).toBe(true)
    click.mockRestore()
  })

  it('аналитика: таблица с подписями, группировка по типам, CSV и бронь из core', async () => {
    const today = bishkekParts().date
    const period = `from=${today.slice(0, 8)}01&to=${today}`
    const fetchMock = mockFetch({
      [`GET /order/api/admin/reports/revenue?${period}&groupBy=day`]: { columns: ['date', 'orders', 'revenue'], rows: [['2025-01-10', '1', '1290.00']] },
      [`GET /order/api/admin/reports/revenue?${period}&groupBy=type`]: { columns: ['type', 'orders', 'revenue'], rows: [['PICKUP', '2', '1640.00']] },
      [`GET /core/api/admin/reports/booking-occupancy?${period}`]: { columns: ['floor', 'hall', 'reservations', 'guests', 'hours', 'noShows'], rows: [] },
      [`GET /order/api/admin/reports/payments?${period}&groupBy=method`]: { columns: ['method', 'payments', 'amount', 'refunded', 'net'], rows: [['CASH', '2', '1940.00', '590.00', '1350.00'], ['total', '2', '1940.00', '590.00', '1350.00']] },
      [`GET /order/api/admin/reports/payments?${period}&groupBy=staff`]: { columns: ['staff', 'payments', 'amount', 'refunded', 'net'], rows: [['online', '1', '350.00', '350.00', '0.00']] },
    })
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: vi.fn(() => 'blob:csv'), revokeObjectURL: vi.fn() }))
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    const user = userEvent.setup()
    page('/admin/analytics')
    expect(await screen.findByRole('columnheader', { name: 'Выручка, сом' })).toBeInTheDocument()
    expect(screen.getByText('1290.00')).toBeInTheDocument()

    await user.selectOptions(screen.getByLabelText('Группировка'), 'type')
    expect(await screen.findByText('С собой')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Скачать CSV' }))
    await vi.waitFor(() => expect(click).toHaveBeenCalled())
    const csvCall = fetchMock.mock.calls.find(([, init]) => new Headers(init?.headers).get('Accept') === 'text/csv')
    expect(csvCall?.[0]).toBe(`/order/api/admin/reports/revenue?${period}&groupBy=type`)

    await user.selectOptions(screen.getByLabelText('Отчёт'), 'payments')
    expect(await screen.findByRole('cell', { name: 'Наличные' })).toBeInTheDocument()
    expect(screen.getByRole('columnheader', { name: 'Возвращено, сом' })).toBeInTheDocument()
    await user.selectOptions(screen.getByLabelText('Группировка'), 'staff')
    expect(await screen.findByText('Онлайн (сам гость)')).toBeInTheDocument()

    await user.selectOptions(screen.getByLabelText('Отчёт'), 'booking-occupancy')
    expect(await screen.findByText('За этот период данных нет')).toBeInTheDocument()
    click.mockRestore()
  })

  it('ссылка QR стола', () => {
    expect(tableUrl('ab c', 'https://foodcity.kg')).toBe('https://foodcity.kg/t/ab%20c')
  })
})
