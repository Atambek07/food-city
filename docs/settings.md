# Настройки и конфигурация

Конфигурация в три уровня:

| Уровень | Где | Кто меняет | Когда применяется |
|---|---|---|---|
| Секреты и адреса | `.env` (образец `.env.example`) | тот, кто разворачивает | при перезапуске контейнера |
| Параметры приложения `app.*` | `application.yml` + `AppProperties` | разработчик | при сборке / перезапуске |
| Бизнес-значения | таблица `setting` в каждой БД | администратор (SQL) | сразу, без перезапуска |

## 1. Переменные окружения (`.env`)

| Переменная | Сервис | Зачем | Проверка при старте |
|---|---|---|---|
| `CORE_DB_URL`, `CORE_DB_USER`, `CORE_DB_PASSWORD` | core | своя БД `core_db` | — |
| `ORDER_DB_URL`, `ORDER_DB_USER`, `ORDER_DB_PASSWORD` | order | своя БД `order_db` | — |
| `JWT_SECRET` | оба | подпись JWT (HS256), одна на оба сервиса | ≥ 32 символов |
| `INTERNAL_KEY` | оба | заголовок `X-Internal-Key` для `/internal/**` | ≥ 16 символов; order требует не `change-me` и ≥ 32 |
| `BANK_HMAC_SECRET` | order | подпись callback учебного банка | не `change-me`, ≥ 32 |
| `ADMIN_PHONE`, `ADMIN_PASSWORD` | core | первый админ (создаётся, если админа ещё нет) | пароль ≥ 8 |
| `TELEGRAM_BOT_TOKEN`, `TELEGRAM_BOT_USERNAME` | order, core | Telegram-бот; пусто — выключен (503 на ссылке) | — |
| `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY` | order | Web Push; пусто — выключен | — |
| `CORE_URL`, `ORDER_URL` | order, core | адрес соседнего сервиса | `http(s)://...` |
| `FRONTEND_ORIGIN` | core | CORS и ссылки в QR-кодах столов | `http(s)://...` |
| `SITE_ADDRESS` | Caddy | адрес сайта на проде (`<ip>.sslip.io` или домен) | — |
| `GRAFANA_ADMIN_PASSWORD` | Grafana | пароль `admin`; локально по умолчанию `admin` | — |
| `ALERT_TELEGRAM_BOT_TOKEN`, `ALERT_TELEGRAM_CHAT_ID` | Grafana | куда слать алерты; пусто — алерты видны только в Grafana | — |

Сгенерировать секрет: `openssl rand -base64 48`. Пара VAPID: `npx web-push generate-vapid-keys`.
Файл `.env` в `.gitignore`; в git лежит только `.env.example` со значениями `change-me`.

Если обязательный параметр не задан или неверен (короткий `JWT_SECRET`, `ORDER_URL` без `http://`), сервис
**не стартует** и пишет в лог, какой именно: `AppProperties` помечен `@Validated` (ЛР 9).

## 2. Параметры приложения (`app.*`)

### core-service (`kg.foodcity.core.common.config.AppProperties`)

| Параметр | По умолчанию | Зачем |
|---|---|---|
| `app.jwt-secret`, `app.internal-key` | из `.env` | см. выше |
| `app.order-url`, `app.frontend-origin` | из `.env` | адрес order, адрес сайта |
| `app.files-dir` | `files` (`/app/files` в Docker) | папка фото блюд, отдаются по `GET /files/**` |
| `app.seed.dir` | `seed` | папка демо-меню (`seed/menu/*.json`), профиль `demo-seed` |
| `app.telegram-bot-username` | из `.env` | ссылка `t.me/<бот>?start=r_<токен брони>` |
| `app.rate-limit.reservations-per-minute` | 10 | заявки на бронь с одного IP |
| `app.rate-limit.logins-per-minute` | 20 | входы с одного IP |
| `app.rate-limit.registrations-per-minute` | 5 | регистрации с одного IP |
| `app.access-ttl` / `app.refresh-ttl` | `PT15M` / `P30D` | срок access и refresh токенов |
| `app.bootstrap-admin.phone/password` | из `.env` | первый админ |
| `app.scheduling.enabled` | `true` (в тестах `false`) | планировщики |

### order-service (`kg.foodcity.order.common.config.AppProperties`)

| Параметр | Зачем |
|---|---|
| `app.jwt-secret`, `app.internal-key`, `app.core-url` | см. выше |
| `app.bank.hmac-secret` | подпись callback учебного банка |
| `app.push.public-key/private-key/subject` | Web Push (VAPID) |
| `app.telegram.token/username` | Telegram-бот |
| `app.rate-limit.orders-per-minute` | анонимные заказы с одного IP в минуту, по умолчанию 10 (персонал без лимита) |

Интервалы планировщиков — строками в `application.yml` (`app.payment.expiry-check-delay`,
`app.preorder.release-check-delay`, `app.bank.callback-retry-delay`, `app.telegram.cleanup-delay`, …):
`@Scheduled` читает их до создания бинов, поэтому они не в `AppProperties`.

### Профили Spring

| Профиль | Где включается | Что меняет |
|---|---|---|
| `dev` | `compose.yaml` | SQL в логе, подробный лог, Swagger открыт |
| `prod` | `compose.prod.yaml` | JSON-лог (ECS), уровень INFO, Swagger закрыт |
| `demo-seed` | `compose.yaml` (core) | при старте загружает демо-меню трёх точек из `seed/menu`, если точки ещё нет |
| `training-bank` | `compose.yaml` (order) | включает учебный банк |

## 3. Бизнес-настройки (таблица `setting`)

Значения по умолчанию кладут миграции Flyway. Ключи — `enum SettingKey` в каждом сервисе, значения читает
`SettingService`, поэтому правка действует сразу. Отдельного экрана нет; меняет администратор SQL-запросом:

```bash
docker compose exec order-db psql -U foodcity -d order_db \
  -c "UPDATE setting SET value = '1500.00' WHERE key = 'delivery.free_from'"
```

Форматы: целое — `8`, деньги — `500.00`, время суток — `05:00`, длительность ISO-8601 — `PT15M`, `PT2H`, `P30D`,
доля — `0.03`, флаг — `true` / `false`.

### core_db

| Ключ | Значение | Где используется |
|---|---|---|
| `workday.start` | `05:00` | начало рабочего дня: сброс стоп-листа |
| `workday.last_reset` | дата | служебный: когда последний раз сбрасывался стоп-лист |
| `booking.min_advance` | `PT1H` | бронь не раньше чем за 1 ч |
| `booking.max_advance` | `P30D` | бронь не дальше чем на 30 дней |
| `booking.duration.default` / `.min` / `.max` | `PT2H` / `PT1H` / `PT6H` | длительность брони |
| `booking.buffer` | `0` | зазор между бронями одного стола |
| `booking.no_show_after` | `PT30M` | `CONFIRMED → NO_SHOW` |
| `booking.deposit.min_guests` | `8` | с какого числа гостей нужен депозит |
| `booking.deposit.per_guest` | `500.00` | сумма депозита на гостя |
| `booking.deposit.refund_before` | `PT24H` | отмена раньше — депозит возвращается |
| `booking.deposit.pay_timeout` | `PT30M` | депозит не оплачен → бронь отменяется |
| `booking.pending_cancel_before` | `PT1H` | неподтверждённая бронь снимается за столько до начала |
| `booking.reminder_before` | `PT1H` | напоминание гостю |
| `bar.drinks_venue` | `drinks` | slug точки с меню напитков |
| `bar.venue_by_floor` | `1:kese,2:kese,3:tez-tez` | этаж стола → точка, чей бармен делает напитки |
| `bar.default_venue` | `kese` | напитки без стола (доставка, «с собой», предзаказ) |

### order_db

| Ключ | Значение | Где используется |
|---|---|---|
| `workday.start` | `05:00` | рабочий день заказа, сброс номеров, дневные отчёты |
| `order.number.prefix` / `.digits` | `F` / `4` | номер `F-0142` |
| `delivery.enabled` | `true` | доставка включена |
| `delivery.fee` | `150.00` | стоимость доставки ниже порога |
| `delivery.free_from` | `1000.00` | доставка бесплатна от этой суммы |
| `delivery.min_total` | `1000.00` | минимальная сумма заказа на доставку |
| `payment.online.timeout` | `PT15M` | автоотмена неоплаченного онлайн-заказа |
| `cashier.unpaid_per_phone` | `1` | лимит неоплаченных кассовых заказов на телефон |
| `guest.qr_ordering.enabled` | `false` | самозаказ гостя по QR (решение владельца — выключен) |
| `guest.call.cooldown` | `PT2M` | пауза между одинаковыми вызовами гостя |
| `staff.handover.timeout` | `PT10M` | срок подтверждения передачи стола |
| `staff.task.timeout` | `PT15M` | срок поручения по умолчанию |
| `alert.guest_wait` | `PT3M` | вызов гостя без ответа → «Срочно» |
| `alert.bill_wait` / `alert.ready_wait` / `alert.no_order_wait` | `PT5M` / `PT5M` / `PT10M` | пороги предупреждений «Зала» |
| `alert.waiter_max_tables` | `8` | перегрузка официанта |
| `telegram.subscription.retention` | `P30D` | срок жизни подписки Telegram |
| `loyalty.earn_rate` / `loyalty.max_spend_share` | `0.03` / `0.30` | не используются: баллы выключены 29.12 |

Публичного API для `delivery.min_total` нет: цифра «от 1000 сом» в тексте главной — в переводах
`frontend/src/i18n/{ru,kg}.json`. Меняя порог, поправьте и тексты.
