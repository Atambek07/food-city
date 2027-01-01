# Справочник API

> Сгенерировано из живых спецификаций `/v3/api-docs` обоих сервисов (springdoc) на стенде `main` от 2027-01-01.
> Полные схемы запросов и ответов — в Swagger UI (`/swagger-ui.html`) или в `/v3/api-docs` самого сервиса.

| Swagger core-service | Swagger order-service |
|---|---|
| ![Swagger core](screenshots/ops-02-swagger-core.png) | ![Swagger order](screenshots/ops-03-swagger-order.png) |

Снаружи (через Caddy или nginx фронта) к пути добавляется префикс сервиса: `/core/...` или `/order/...`.
Пример: `GET /api/venues` core-service снаружи — `GET /core/api/venues`. Пути `/internal/**` снаружи закрыты (404).

Колонка «Доступ» — из `SecurityConfig` сервиса: 🌐 без входа, 🔑 любой вошедший, роль — нужен JWT с этой ролью (см. [роли и права](roles.md)), 🔒 только между сервисами по заголовку `X-Internal-Key`. Проверку «своя точка / свой зал» делает сервис уже внутри (ответ 403).

- [core-service](#core-service-8081--90-операций)
- [order-service](#order-service-8082--101-операций)

## core-service (:8081) — 90 операций

### Пользователи

Админка: сотрудники и клиенты

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/users` | ADMIN | Сотрудники и клиенты, фильтр по роли |
| `POST` | `/api/admin/users` | ADMIN | Создать сотрудника |
| `GET` | `/api/admin/users/{id}` | ADMIN | Пользователь по id |
| `PUT` | `/api/admin/users/{id}` | ADMIN | Изменить пользователя (роль, точка, зал, active, пароль) |
| `DELETE` | `/api/admin/users/{id}` | ADMIN | Удалить пользователя (есть связанные данные → 409, используйте active=false) |

### Зоны

Зоны для брони целиком (банкет)

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/zones` | ADMIN | Зоны |
| `POST` | `/api/admin/zones` | ADMIN | Создать зону |
| `GET` | `/api/admin/zones/{id}` | ADMIN | Зона |
| `PUT` | `/api/admin/zones/{id}` | ADMIN | Изменить зону |
| `DELETE` | `/api/admin/zones/{id}` | ADMIN | Удалить зону (есть столы или брони → 409) |

### Баннеры

Баннеры акций на главной

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/banners` | ADMIN | Админка: все баннеры, включая неактивные |
| `POST` | `/api/admin/banners` | ADMIN | Админка: создать баннер (endsAt раньше startsAt → 400) |
| `GET` | `/api/admin/banners/{id}` | ADMIN | Админка: баннер по id |
| `PUT` | `/api/admin/banners/{id}` | ADMIN | Админка: изменить баннер |
| `DELETE` | `/api/admin/banners/{id}` | ADMIN | Админка: удалить баннер |
| `GET` | `/api/banners` | 🌐 все | Баннеры на главной: только активные сейчас, по sortOrder |

### Бронь

Бронирование столов и зон (гость, клиент)

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/booking/availability` | 🌐 все | Свободные столы и зоны на дату, время и число гостей |
| `GET` | `/api/me/reservations` | CUSTOMER | Мои брони (клиент), новые сверху |
| `POST` | `/api/reservations` | 🌐 все | Создать бронь (409 — место заняли или лимит броней на телефон) |
| `GET` | `/api/reservations/{token}` | 🌐 все | Бронь по секретной ссылке /b/{token} (телефон замаскирован) |
| `POST` | `/api/reservations/{token}/cancel` | 🌐 все | Гость отменяет бронь (депозит — по сроку возврата) |
| `GET` | `/api/reservations/{token}/telegram-link` | 🌐 все | Ссылка на Telegram-бота для уведомлений по брони (AT-03 №22) |

### Касса: брони

Брони на день, подтверждение, «Гости пришли», отмена, неявка

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/cashier/reservations` | CASHIER, ADMIN, FLOOR_ADMIN | Брони на день (по времени начала) |
| `POST` | `/api/cashier/reservations/{id}/cancel` | CASHIER, ADMIN | Отменить или отклонить с причиной → CANCELLED |
| `POST` | `/api/cashier/reservations/{id}/confirm` | CASHIER, ADMIN | Подтвердить: PENDING → CONFIRMED |
| `POST` | `/api/cashier/reservations/{id}/no-show` | CASHIER, ADMIN | Неявка вручную: CONFIRMED → NO_SHOW (после начала брони) |
| `POST` | `/api/cashier/reservations/{id}/seat` | CASHIER, ADMIN | Гости пришли: CONFIRMED → SEATED |

### Блюда

Менеджер точки: блюда меню своей точки

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/manage/dishes` | VENUE_MANAGER | Блюда своей точки, все (и в стоп-листе, и скрытые по расписанию); фильтр по категории |
| `POST` | `/api/manage/dishes` | VENUE_MANAGER | Создать блюдо в своей точке (категория — той же точки) |
| `GET` | `/api/manage/dishes/{id}` | VENUE_MANAGER | Блюдо по id (чужая точка → 403) |
| `PUT` | `/api/manage/dishes/{id}` | VENUE_MANAGER | Изменить блюдо (нужна текущая version; устарела → 409) |
| `DELETE` | `/api/manage/dishes/{id}` | VENUE_MANAGER | Удалить блюдо |
| `PATCH` | `/api/manage/dishes/{id}/availability` | COOK, VENUE_MANAGER | Стоп-лист блюда: повар или менеджер своей точки (available=false — на стоп) |
| `POST` | `/api/manage/dishes/{id}/image` | VENUE_MANAGER | Загрузить фото блюда (поле file: JPEG, PNG или WebP до 5 МБ) |

### Модификаторы: группы

Менеджер точки: группы выбора у блюд своей точки (SINGLE/MULTI)

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/manage/modifier-groups` | VENUE_MANAGER | Группы блюда с вариантами (чужое блюдо → 403, нет такого блюда → пустой список) |
| `POST` | `/api/manage/modifier-groups` | VENUE_MANAGER | Создать группу у блюда своей точки (SINGLE → maxSelect 1; minSelect ≤ maxSelect; required → minSelect ≥ 1, иначе 400) |
| `GET` | `/api/manage/modifier-groups/{id}` | VENUE_MANAGER | Группа по id с вариантами (чужая точка → 403) |
| `PUT` | `/api/manage/modifier-groups/{id}` | VENUE_MANAGER | Изменить группу (те же правила; можно перенести на другое блюдо своей точки) |
| `DELETE` | `/api/manage/modifier-groups/{id}` | VENUE_MANAGER | Удалить группу вместе с её вариантами |

### Модификаторы: варианты

Менеджер точки: варианты групп с доплатой и стоп-листом

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/manage/modifier-options` | VENUE_MANAGER | Варианты группы (чужая группа → 403, нет такой группы → пустой список) |
| `POST` | `/api/manage/modifier-options` | VENUE_MANAGER | Создать вариант в группе своей точки (доплата ≥ 0) |
| `GET` | `/api/manage/modifier-options/{id}` | VENUE_MANAGER | Вариант по id (чужая точка → 403) |
| `PUT` | `/api/manage/modifier-options/{id}` | VENUE_MANAGER | Изменить вариант (в том числе available = false — стоп-лист варианта) |
| `DELETE` | `/api/manage/modifier-options/{id}` | VENUE_MANAGER | Удалить вариант |
| `PATCH` | `/api/manage/modifier-options/{id}/availability` | COOK, VENUE_MANAGER | Стоп-лист варианта: повар или менеджер своей точки (available=false — на стоп) |

### Вход

Регистрация, вход, профиль

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `POST` | `/api/auth/login` | 🌐 все | Вход по телефону и паролю (клиент и персонал) |
| `POST` | `/api/auth/refresh` | 🌐 все | Новая пара токенов по refresh |
| `POST` | `/api/auth/register` | 🌐 все | Регистрация клиента (роль CUSTOMER) и сразу токены |
| `GET` | `/api/me` | 🔑 любой вход | Текущий пользователь |

### Залы

Админка: залы (этажи) фуд-холла

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/halls` | ADMIN, FLOOR_ADMIN | Все залы (по этажам) |
| `POST` | `/api/admin/halls` | ADMIN | Создать зал |
| `GET` | `/api/admin/halls/{id}` | ADMIN | Зал по id |
| `PUT` | `/api/admin/halls/{id}` | ADMIN | Изменить зал |
| `DELETE` | `/api/admin/halls/{id}` | ADMIN | Удалить зал (есть столы или официанты → 409) |

### internal

Вызовы order-service

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `POST` | `/internal/quote` | 🔒 X-Internal-Key | Цены, модификаторы, стоп-лист, расписание, «временно закрыто», стол (order → core) |
| `POST` | `/internal/reservations/{id}/deposit-paid` | 🔒 X-Internal-Key | Депозит оплачен: AWAITING_DEPOSIT → PENDING (повтор — 204 без изменений) |
| `PUT` | `/internal/venues/{id}/rating` | 🔒 X-Internal-Key | Рейтинг точки после отзыва (order → core) |

### Часы работы

Расписание точки по дням недели

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `PUT` | `/api/admin/venues/{id}/hours` | ADMIN | Админка: часы работы любой точки (полная замена, 24/7 = 00:00–24:00) |
| `PUT` | `/api/manage/venues/{id}/hours` | VENUE_MANAGER | Менеджер: часы работы своей точки (полная замена, 24/7 = 00:00–24:00) |

### Столы

Столы в залах и вход по QR

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `PUT` | `/api/admin/halls/{id}/layout` | ADMIN |  |
| `GET` | `/api/admin/tables` | ADMIN, FLOOR_ADMIN | Админка: столы, можно одного зала (?hallId=) |
| `POST` | `/api/admin/tables` | ADMIN | Админка: создать стол (qrToken выдаёт сервер) |
| `GET` | `/api/admin/tables/qr.pdf` | ADMIN | Админка: PDF с QR активных столов, можно одного зала (?hallId=) |
| `GET` | `/api/admin/tables/{id}` | ADMIN | Админка: стол по id |
| `PUT` | `/api/admin/tables/{id}` | ADMIN | Админка: изменить стол (qrToken не меняется) |
| `DELETE` | `/api/admin/tables/{id}` | ADMIN | Админка: удалить стол |
| `GET` | `/api/tables/{qrToken}` | 🌐 все | Стол по QR-токену (гость, без входа) |
| `GET` | `/api/waiter/tables` | WAITER | Официант: стол своего зала по номеру |

### Категории меню

Менеджер точки: разделы меню своей точки

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/manage/categories` | VENUE_MANAGER | Категории своей точки (в порядке меню) |
| `POST` | `/api/manage/categories` | VENUE_MANAGER | Создать категорию в своей точке (точка — из токена) |
| `GET` | `/api/manage/categories/{id}` | VENUE_MANAGER | Категория по id (чужая точка → 403) |
| `PUT` | `/api/manage/categories/{id}` | VENUE_MANAGER | Изменить категорию |
| `DELETE` | `/api/manage/categories/{id}` | VENUE_MANAGER | Удалить категорию (есть блюда → 409) |

### Точки

Точки фуд-холла

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/venues` | ADMIN | Админка: все точки |
| `POST` | `/api/admin/venues` | ADMIN | Админка: создать точку |
| `GET` | `/api/admin/venues/{id}` | ADMIN | Админка: точка по id |
| `PUT` | `/api/admin/venues/{id}` | ADMIN | Админка: изменить точку |
| `GET` | `/api/venues` | 🌐 все | Список точек для главной (в порядке sort_order) |

### audit

Журнал действий сотрудников

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/audit` | ADMIN | Журнал действий: свежие сверху, до 200 записей |

### Отчёты

Аналитика админа: заполняемость брони по этажам

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/reports/booking-occupancy` | ADMIN | Заполняемость брони по этажам |

### Комбо

Менеджер точки: комбо из блюд своей точки (фикс. цена, слоты, окно времени)

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/manage/combos` | VENUE_MANAGER | Комбо своей точки |
| `POST` | `/api/manage/combos` | VENUE_MANAGER | Создать комбо (в слотах только блюда своей точки, иначе 400) |
| `GET` | `/api/manage/combos/{id}` | VENUE_MANAGER | Комбо по id (чужая точка → 403) |
| `PUT` | `/api/manage/combos/{id}` | VENUE_MANAGER | Изменить комбо (слоты заменяются целиком) |
| `DELETE` | `/api/manage/combos/{id}` | VENUE_MANAGER | Удалить комбо |

### Меню

Гость: меню точки и поиск блюд, без входа

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/search` | 🌐 все | Поиск блюд во всех точках: по названию KG/RU и тегам (все теги сразу), 20 на страницу |
| `GET` | `/api/venues/{slug}/menu` | 🌐 все | Меню точки одним запросом: категории → блюда → модификаторы (нет точки → 404) |

### Повара точки

Менеджер: повара своей точки

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/manage/cooks` | VENUE_MANAGER | Повара своей точки |
| `POST` | `/api/manage/cooks` | VENUE_MANAGER | Добавить повара своей точки |
| `PUT` | `/api/manage/cooks/{id}` | VENUE_MANAGER | Изменить или отключить повара своей точки |

## order-service (:8082) — 101 операций

### waiter

Телефон официанта

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `POST` | `/api/waiter/orders/{id}/mark-paid` | WAITER | «Оплачено» у стола: CASH, CARD или QR (QR-терминал заведения) |
| `GET` | `/api/waiter/ready` | WAITER | Готовые к подаче подзаказы своего зала |
| `GET` | `/api/waiter/tables/{number}/bill` | WAITER | Счёт по столу, разбитый по точкам |
| `POST` | `/api/waiter/venue-orders/{id}/served` | WAITER | «Подано»: READY → HANDED_OVER |

### guest

Гость за столом по QR: статус блюд, вызов официанта, счёт, пожелание (без входа)

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/guest/tables/{qrToken}` | 🌐 все | Текущее посещение стола по QR (404 — стол ещё не открыт) |
| `POST` | `/api/guest/visits/{token}/requests` | 🌐 все | Позвать официанта, попросить счёт или оставить пожелание |

### cashier

Касса-оператор

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/cashier/orders` | CASHIER | Поиск по номеру и телефону; без q — незавершённые заказы |
| `POST` | `/api/cashier/orders` | CASHIER | Заказ за гостя (оплата на месте, сразу на кухню); 201 — создан, 200 — повтор Idempotency-Key |
| `POST` | `/api/cashier/orders/{id}/assign-courier` | CASHIER | Назначить курьера: READY_FOR_DELIVERY → OUT_FOR_DELIVERY (наличные — без оплаты, AT-00 №13) |
| `POST` | `/api/cashier/orders/{id}/cancel` | CASHIER | Отменить неоплаченный заказ с причиной |
| `POST` | `/api/cashier/orders/{id}/delivered` | CASHIER | «Доставлено»: OUT_FOR_DELIVERY → COMPLETED (наличные — после оплаты) |
| `POST` | `/api/cashier/orders/{id}/mark-paid` | CASHIER | Отметить оплату на кассе (по умолчанию наличные) |
| `POST` | `/api/cashier/orders/{id}/refund` | CASHIER | Возврат: отменить невыданные подзаказы и вернуть деньги |
| `GET` | `/api/cashier/shift` | CASHIER | Текущая кассовая смена и последние 10 |
| `POST` | `/api/cashier/shift/close` | CASHIER | Закрыть смену: пересчитанные наличные → расчёт и расхождение |
| `POST` | `/api/cashier/shift/movements` | CASHIER | Внесение или изъятие наличных с причиной |
| `POST` | `/api/cashier/shift/open` | CASHIER | Открыть смену с остатком в кассе (уже открыта → 409) |
| `GET` | `/api/staff/cash-registers` | WAITER, CASHIER, COOK, VENUE_MANAGER | Открытые кассы (кассовые смены) — выбрать, куда отнести наличные |

### Отчёты

Аналитика админа: выручка, средний чек, топ блюд, время готовки, загрузка

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/reports/{report}` | ADMIN | Отчёт таблицей |
| `GET` | `/api/manage/reports/{report}` | VENUE_MANAGER | Отчёт своей точки таблицей (менеджер, AT-13b) |

### kitchen

Экран кухни

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/kitchen/orders` | COOK, VENUE_MANAGER | Подзаказы своей точки (фильтр по статусу и цеху) |
| `POST` | `/api/kitchen/orders/{id}/accept` | COOK, VENUE_MANAGER | Принять подзаказ с ETA: NEW → COOKING |
| `POST` | `/api/kitchen/orders/{id}/cancel` | COOK, VENUE_MANAGER | Отменить подзаказ с причиной |
| `POST` | `/api/kitchen/orders/{id}/delay` | COOK, VENUE_MANAGER | Задержка готовящегося подзаказа: +минуты и причина (R3) |
| `POST` | `/api/kitchen/orders/{id}/handed` | COOK, VENUE_MANAGER | «Выдано»: READY → HANDED_OVER |
| `POST` | `/api/kitchen/orders/{id}/ready` | COOK, VENUE_MANAGER | «Готово»: весь подзаказ, позиции одного цеха (station) или одна позиция (item, R3b) |
| `POST` | `/api/kitchen/orders/{id}/rollback` | COOK, VENUE_MANAGER | Откатить ошибочный статус на шаг: READY → COOKING, HANDED_OVER → READY (R3c) |

### Отзывы

Отзывы на подзаказ, ответ менеджера, скрытие админом

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/reviews` | ADMIN | Отзывы точки со скрытыми (админ) |
| `PATCH` | `/api/admin/reviews/{id}/hidden` | ADMIN | Скрыть или показать отзыв |
| `GET` | `/api/manage/reviews` | VENUE_MANAGER | Отзывы своей точки (со скрытыми) |
| `PUT` | `/api/manage/reviews/{id}/reply` | VENUE_MANAGER | Ответ менеджера на отзыв своей точки |
| `GET` | `/api/reviews` | 🌐 все | Отзывы точки, без скрытых, новые сверху |
| `POST` | `/api/reviews` | CUSTOMER | Оставить отзыв на подзаказ своего завершённого заказа |

### notify

Telegram и Web Push: ссылка на бота, подписка браузера, уведомления о брони от core

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `POST` | `/api/orders/{token}/push-subscribe` | 🌐 все | Подписка на Web Push по заказу |
| `GET` | `/api/orders/{token}/telegram-link` | 🌐 все | Ссылка на Telegram-бота для заказа (503 — бот не настроен) |
| `GET` | `/api/push/public-key` | 🌐 все | VAPID-ключ для подписки браузера (503 — Web Push выключен) |
| `POST` | `/api/reservations/{token}/push-subscribe` | 🌐 все | Подписка на Web Push по брони |
| `POST` | `/internal/notify` | 🔒 X-Internal-Key | Уведомить гостя о брони (core → order) |

### visits

Обслуживание стола: открыть, счёт, оплата, освободить

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/visits` | WAITER | Незакрытые столы моего зала |
| `POST` | `/api/visits` | WAITER | Открыть стол (только на смене; стол занят → 409) |
| `GET` | `/api/visits/{id}` | WAITER | Стол: заказы, счёт по точкам, остаток |
| `POST` | `/api/visits/{id}/cleaned` | WAITER | Стол убран → свободен |
| `POST` | `/api/visits/{id}/fire` | WAITER | Подать курс: подзаказы стола этого курса уходят на кухню (R3b) |
| `POST` | `/api/visits/{id}/merge` | WAITER | Объединить столы: заказы стола sourceVisitId — в этот визит, стол-источник освобождается |
| `POST` | `/api/visits/{id}/move` | WAITER | Пересадить гостей за другой стол (свободный; занят — 409) |
| `POST` | `/api/visits/{id}/pay` | WAITER | Оплачено: весь стол одним способом (CASH, CARD, QR) |
| `POST` | `/api/visits/{id}/payments` | WAITER | Платёж стола: часть или весь остаток, любой способ, сдача с наличных (R4a, Idempotency-Key) |
| `POST` | `/api/visits/{id}/release` | WAITER | Гости ушли: оплаченный стол → уборка, стол без заказов → свободен |
| `POST` | `/api/visits/{id}/request-bill` | WAITER | Гость просит счёт |

### admin

Администратор

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/couriers` | ADMIN, CASHIER | Курьеры (?active=true — только включённые) |
| `POST` | `/api/admin/couriers` | ADMIN | Добавить курьера |
| `GET` | `/api/admin/couriers/{id}` | ADMIN | Курьер |
| `PUT` | `/api/admin/couriers/{id}` | ADMIN | Изменить курьера |
| `DELETE` | `/api/admin/couriers/{id}` | ADMIN | Удалить курьера (возил доставки — 409, выключите его) |

### audit

Журнал действий сотрудников

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/audit` | ADMIN | Журнал действий: свежие сверху, до 200 записей |

### payments

Онлайн-оплата, callback банка, депозит брони

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `POST` | `/api/orders/{token}/payment` | 🌐 все | Новый платёж после отказа в банке (пока заказ ждёт оплаты) |
| `POST` | `/api/payments/callback` | 🌐 все | Callback учебного банка (HMAC-SHA256 в X-Bank-Signature) |
| `GET` | `/api/payments/{id}` | 🌐 все | Платёж для страницы /pay/{id} (нужен ?token= заказа) |
| `POST` | `/internal/payments` | 🔒 X-Internal-Key | Платёж депозита брони (core → order): 201 — создан, 200 — повтор |
| `POST` | `/internal/payments/{id}/cancel` | 🔒 X-Internal-Key | Аннулировать неоплаченный депозит брони (core → order): PENDING → EXPIRED |
| `POST` | `/internal/payments/{id}/refund` | 🔒 X-Internal-Key | Возврат депозита брони (core → order) |

### bank

Учебный банк (имитация внешнего банка)

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/bank/api/payments/{id}` | 🌐 все | Данные платежа для страницы банка |
| `POST` | `/bank/api/payments/{id}/confirm` | 🌐 все | «Оплатить»: PENDING → PAID, банк шлёт callback с HMAC |
| `POST` | `/bank/api/payments/{id}/decline` | 🌐 все | «Отклонить»: PENDING → FAILED, банк шлёт callback с HMAC |

### internal

Вызовы core-service → order-service (X-Internal-Key)

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `POST` | `/internal/orders/cancel-by-reservation` | 🔒 X-Internal-Key | Отменить предзаказ по id брони (ответ на preorder потерян); нет предзаказа — 404 |
| `POST` | `/internal/orders/preorder` | 🔒 X-Internal-Key | Предзаказ к брони: 201 — создан, 200 — повтор с тем же Idempotency-Key |
| `POST` | `/internal/orders/{id}/cancel` | 🔒 X-Internal-Key | Отменить предзаказ отменённой брони (неначатые подзаказы; повтор — 200) |

### shifts

Смены и перерывы сотрудников

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/shifts` | ADMIN | Смены за день по Бишкеку |
| `POST` | `/api/staff/shifts/break/end` | WAITER, CASHIER, COOK, VENUE_MANAGER | Закончить перерыв |
| `POST` | `/api/staff/shifts/break/start` | WAITER, CASHIER, COOK, VENUE_MANAGER | Начать перерыв |
| `POST` | `/api/staff/shifts/end` | WAITER, CASHIER, COOK, VENUE_MANAGER | Закончить смену (есть незакрытые столы → 409) |
| `GET` | `/api/staff/shifts/me` | WAITER, CASHIER, COOK, VENUE_MANAGER | Моя текущая смена и последние 30 |
| `POST` | `/api/staff/shifts/start` | WAITER, CASHIER, COOK, VENUE_MANAGER | Начать смену (уже начата → 409) |

### public

Табло

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/board` | 🌐 все | Табло: номера «Готовится» и «Готово» за рабочий день |

### orders

Корзина, оформление, статус заказа гостя

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/me/orders` | CUSTOMER | Мои заказы (клиент со входом): последние 50, новые сверху |
| `POST` | `/api/orders` | 🌐 все | Оформить заказ (201 — создан, 200 — повтор с тем же Idempotency-Key) |
| `POST` | `/api/orders/quote` | 🌐 все | Расчёт корзины на сервере |
| `GET` | `/api/orders/{token}` | 🌐 все | Заказ по секретной ссылке /o/{token} |
| `POST` | `/api/orders/{token}/cancel` | 🌐 все | Гость отменяет заказ (пока кухня не приняла) |

### assignment-controller

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/assignments` | ADMIN |  |
| `PUT` | `/api/admin/assignments/{shiftId}` | ADMIN |  |
| `GET` | `/api/staff/assignments/me` | WAITER, CASHIER, COOK, VENUE_MANAGER |  |

### floor-controller

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/floor` | ADMIN, FLOOR_ADMIN | Столы зала, официанты, предупреждения, запросы и поручения за сутки |
| `POST` | `/api/admin/visits/{id}/waiter` | ADMIN, FLOOR_ADMIN | Переназначить стол официанту зала на смене (сразу, в журнал) |

### Админка: заказы

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/admin/orders` | ADMIN, VENUE_MANAGER | Заказы с фильтрами по точке, статусу, типу, каналу, дням, номеру и телефону; свежие сверху |

### staff

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `POST` | `/api/admin/requests/{id}/cancel` | ADMIN, FLOOR_ADMIN | R6: администратор отменяет поручение или запрос |
| `POST` | `/api/admin/requests/{id}/done` | ADMIN, FLOOR_ADMIN | R6: администратор закрывает вызов или запрос |
| `POST` | `/api/admin/tasks` | ADMIN, FLOOR_ADMIN | R6: поручение сотруднику на смене (администратор) |
| `GET` | `/api/staff/colleagues` | WAITER, CASHIER, COOK, VENUE_MANAGER | Официанты моего зала на смене — кому передать стол |
| `GET` | `/api/staff/requests` | WAITER, CASHIER, COOK, VENUE_MANAGER | Мои запросы за сутки: от меня, мне и всем в моём зале |
| `POST` | `/api/staff/requests` | WAITER, CASHIER, COOK, VENUE_MANAGER | Создать запрос; HANDOVER — передать свой стол официанту своего зала |
| `POST` | `/api/staff/requests/{id}/accept` | WAITER, CASHIER, COOK, VENUE_MANAGER | Принять передачу стола: ответственный меняется сразу |
| `POST` | `/api/staff/requests/{id}/decline` | WAITER, CASHIER, COOK, VENUE_MANAGER | Отклонить (адресат) или отозвать (отправитель) |
| `POST` | `/api/staff/requests/{id}/done` | WAITER, CASHIER, COOK, VENUE_MANAGER | Выполнено (не для передачи стола) |
| `POST` | `/api/staff/venue-orders/{id}/rush` | WAITER, ADMIN | «Срочно»: приоритет подзаказа на кухне (официант своего зала, администратор) |

### external-order-controller

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `POST` | `/api/cashier/external-orders` | CASHIER |  |

### config

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/config` | 🌐 все | Публичные флаги: можно ли гостю самому заказать за столом по QR |

### customer

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/me/addresses` | CUSTOMER | Сохранённые адреса доставки (последние 5, новые сверху) |
| `DELETE` | `/api/me/addresses/{id}` | CUSTOMER | Удалить свой сохранённый адрес (чужой или несуществующий — 404) |

### staff-chat-controller

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `GET` | `/api/staff/chat` | WAITER, CASHIER, COOK, VENUE_MANAGER |  |
| `POST` | `/api/staff/chat` | WAITER, CASHIER, COOK, VENUE_MANAGER |  |
| `GET` | `/api/staff/chat/contacts` | WAITER, CASHIER, COOK, VENUE_MANAGER |  |

