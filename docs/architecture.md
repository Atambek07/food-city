# Архитектура

Food City — два backend-сервиса на Spring Boot, у каждого своя PostgreSQL, и SPA на React.
Решения с обоснованием — в [ADR](adr/); здесь — как система устроена сейчас (`main`, январь 2027).

## 1. Контекст (C4, уровень 1)

```mermaid
flowchart TB
    guest["Гость / клиент<br/>телефон, браузер"]
    staff["Персонал<br/>повар, официант, кассир,<br/>менеджер, админ этажа, админ"]
    board["Табло и планшет-меню в зале"]
    courier["Курьер<br/>без входа в систему"]
    agg["Glovo / Яндекс Еда<br/>заказ вводит кассир"]
    system["Food City<br/>меню, заказы, бронь, оплата,<br/>кухня, касса, зал"]
    tg["Telegram Bot API"]
    push["Web Push сервисы браузеров"]

    guest -->|"меню, доставка, бронь, оплата, статус, вызов официанта"| system
    staff -->|"кухня, касса, официант, зал, админка"| system
    board -->|"читает статусы и меню"| system
    agg -.->|"через кассира"| staff
    courier -.->|"звонит кассиру: «доставлено»"| staff
    system -->|"уведомления"| tg
    system -->|"уведомления"| push
```

Учебный банк — часть системы (пакет `bank` в order-service), снаружи он не виден. Настоящие банки, ККМ и
r_keeper в проект не входят.

## 2. Контейнеры (C4, уровень 2)

```mermaid
flowchart TB
    spa["frontend<br/>React 19 SPA / PWA<br/>nginx :80"]
    caddy["Caddy :80/:443<br/>HTTPS Let's Encrypt,<br/>маршруты, заголовки безопасности"]
    core["core-service :8081<br/>пользователи и JWT, точки, часы,<br/>залы, столы, QR, меню, модификаторы,<br/>комбо, стоп-лист, бронь, фото, баннеры"]
    order["order-service :8082<br/>заказы и подзаказы, кухня, официант,<br/>визиты, касса и смены, доставка,<br/>оплата + учебный банк, отзывы,<br/>уведомления, зал, отчёты"]
    coredb[("PostgreSQL 16<br/>core_db")]
    orderdb[("PostgreSQL 16<br/>order_db")]
    files[["volume core-files<br/>фото блюд"]]
    prom["Prometheus"]
    graf["Grafana"]

    spa --> caddy
    caddy -->|"/core/* REST + JWT"| core
    caddy -->|"/order/* REST + JWT, /order/ws STOMP"| order
    caddy -->|"/grafana/*"| graf
    order <-->|"/internal/** + X-Internal-Key"| core
    core --> coredb
    core --> files
    order --> orderdb
    prom -->|"/actuator/prometheus, 15 с"| core
    prom --> order
    graf --> prom
```

**Правило:** сервис ходит только в свою БД. Ссылки между базами (`customer_id`, `venue_id`, `dish_id`,
`reservation_id`, `preorder_order_id`) — числа без внешнего ключа; данные другого сервиса берутся через
`/internal/**` или хранятся снимком (ADR 0005). Поэтому, если core упал, кухня, касса и статусы работают,
а новые заказы получают 503.

### Маршрутизация

У сервисов пересекаются пути (`/api/me`, `/api/cashier/*`, `/api/admin/*`), поэтому снаружи у каждого свой префикс:

| Снаружи | Куда | Кто срезает префикс |
|---|---|---|
| `/core/*` | core-service:8081 | Caddy (прод), nginx фронта (compose), Vite proxy (dev) |
| `/order/*`, `/order/ws` | order-service:8082 | то же |
| `/core/internal/*`, `/order/internal/*` | 404 | Caddy / nginx |
| `/core/actuator/prometheus`, `/order/actuator/prometheus` | 404 | Caddy |
| `/grafana/*` | Grafana | Caddy |
| остальное | SPA (nginx, `try_files` → `index.html`) | — |

## 3. Межсервисные вызовы

`RestClient`, заголовок `X-Internal-Key`, короткие тайм-ауты в каждом клиенте (подключение 1–2 с, чтение до 5 с). Вызовы order → core повторяются до 3 раз
(`@Retryable`, пауза 200 → 400 мс) только при 5xx и тайм-ауте; 4xx не повторяется; попытки кончились — 503.

| Направление | Вызов | Зачем |
|---|---|---|
| order → core | `POST /internal/quote` | цены, доплаты, правила модификаторов, стоп-лист, часы работы и расписание блюд на момент заказа, данные стола, куда идут напитки |
| order → core | `GET /api/tables/{qrToken}` | стол по QR при заказе и визите |
| order → core | `PUT /internal/venues/{id}/rating` | пересчитать рейтинг точки после отзыва |
| order → core | `POST /internal/reservations/{id}/deposit-paid` | депозит оплачен → бронь «Ждёт подтверждения» |
| core → order | `POST /internal/orders/preorder` | создать предзаказ еды к брони |
| core → order | `POST /internal/orders/{id}/cancel`, `/internal/orders/cancel-by-reservation` | отменить предзаказ вместе с бронью |
| core → order | `POST /internal/payments` | создать платёж депозита в учебном банке |
| core → order | `POST /internal/payments/{id}/refund`, `/cancel` | вернуть или отменить депозит |
| core → order | `POST /internal/notify` | уведомить гостя о брони (каналы — в order) |

Планировщик броней в core вызывает order параллельно: `CompletableFuture` на виртуальных потоках, не больше
8 одновременно, у каждого вызова `orTimeout(10 с)`; сбой одной брони не мешает остальным.

## 4. Реальное время (WebSocket / STOMP)

Endpoint `/ws` в order-service (снаружи `/order/ws`). События отправляются **после коммита транзакции**
(`@TransactionalEventListener(phase = AFTER_COMMIT)` + `@Async`), поэтому экран никогда не увидит статус,
которого нет в БД. Доступ к топикам проверяет `ChannelInterceptor`: JWT передаётся в заголовке STOMP `CONNECT`.

| Топик | Кто слушает | Доступ |
|---|---|---|
| `/topic/orders/{publicToken}` | страница заказа гостя | знание токена |
| `/topic/payments/{paymentId}` | страница оплаты | id платежа |
| `/topic/board` | табло | все |
| `/topic/kitchen/{venueId}` | кухня точки | COOK, VENUE_MANAGER своей точки |
| `/topic/waiter/{hallId}` | официанты зала | WAITER своего зала |
| `/topic/cashier` | касса | CASHIER, ADMIN |
| `/topic/admin`, `/topic/staff-hall/{hallId}` | экран «Зал» | ADMIN, FLOOR_ADMIN своего зала |
| `/topic/staff/{userId}` | личные запросы и поручения | сам сотрудник |
| `/topic/staff-chat` | чат сотрудников | персонал |
| `/user/queue/notifications` | личные уведомления вошедшего гостя (`convertAndSendToUser`) | CUSTOMER, адресат — `sub` из токена |

## 5. Безопасность

- JWT (HS256) выпускает core: `/api/auth/login|register|refresh`; access 15 мин, refresh 30 дней (в БД не
  хранится; в нём `ver` — версия сессий пользователя, смена пароля её увеличивает и старые refresh отклоняются). order проверяет подпись тем же `JWT_SECRET` (ADR 0002). Claims: `sub`, `role`, `name`,
  `venueId`, `hallId`.
- Пароли — BCrypt (не длиннее 72 байт — предел BCrypt).
- Rate limit (`RateLimitFilter` в core): брони 10, входы 20, регистрации 5 в минуту с одного IP → 429.
  В order (`OrderRateLimitFilter`): анонимные заказы — 10 в минуту с IP; официант, кассир и админ — без лимита.
  `LoginAttempts`: 10 неверных паролей — телефон заблокирован на 15 минут.
- Callback учебного банка подписан HMAC-SHA256 ключом `BANK_HMAC_SECRET`; неверная подпись — 403.
- `Idempotency-Key` на создании заказа, кассовых и оплатных операциях: повтор с тем же ключом возвращает
  уже созданное, с тем же ключом и другим телом — 409.
- CORS — только адрес фронта (`FRONTEND_ORIGIN`). Секреты — только в `.env` (в git — `.env.example`).
- Caddy на проде: HSTS, CSP (в т. ч. `wss://{host}`), `X-Frame-Options: DENY`, без заголовка `Server`;
  Swagger закрыт переменными `SPRINGDOC_*` в `compose.prod.yaml`.
- Файлы: тип по первым байтам (JPEG, PNG, WebP), фото до 5 МБ; больше 5 МБ или чужой тип — 400, больше 10 МБ
  режет сам Spring (и Caddy на проде) — 413. Имя генерирует сервер — обход каталогов невозможен.

## 6. Пакеты

Пакеты **по фичам**: в одной папке entity, repository, service, controller и `dto/`. Эталон для копирования —
`core-service/src/main/java/kg/foodcity/core/venue`.

```
core-service  kg.foodcity.core
├── common/     error (ProblemDetail), security (JWT, InternalKeyFilter, OwnershipGuard, RateLimitFilter),
│               config (AppProperties, Clock Asia/Bishkek, RestClient, кэш, пулы), i18n (тексты ошибок KG/RU)
├── auth/       вход, регистрация, refresh, сотрудники, повара менеджера, первый админ
├── venue/      точки и часы работы (эталон модуля)
├── hall/ table/  залы, столы, QR, планировка, PDF с QR
├── category/ dish/ modifier/ combo/ menu/   меню, стоп-лист, публичное меню и поиск, кэш
├── quote/      расчёт корзины для order (/internal/quote)
├── booking/    зоны, брони, доступность, депозит, планировщик (NO_SHOW, напоминания)
├── banner/ file/ setting/ audit/ seed/      баннеры, фото, настройки, журнал, демо-меню

order-service kg.foodcity.order
├── common/     error, security, config, ws (STOMP, ChannelInterceptor, публикация после коммита)
├── order/      заказ, подзаказы, позиции, state machine, номера F-NNNN, quote-клиент
├── kitchen/ waiter/ visit/ cashier/ delivery/ courier/
├── payment/    PaymentProvider: CASH, TRAINING_BANK; callback; депозиты; автоотмена
├── bank/       учебный банк («чужой сервис»: общается с payment только HTTP-callback)
├── floor/ assignment/ shift/ staffrequest/ chat/   «Зал», назначения, смены, запросы и поручения, чат
├── guest/      гость за столом по QR: визит, вызовы
├── notify/     Telegram, Web Push, личная очередь
├── review/ report/ history/ board/ setting/ audit/
```

## 7. Правила слоёв

1. `Controller → Service → Repository`, обратных вызовов нет; контроллер не ходит в репозиторий.
2. Контроллер тонкий: DTO (record + Bean Validation) на вход, один вызов сервиса, DTO на выход.
3. Логика, `@Transactional`, проверки владения и state machine — только в сервисе.
4. Entity наружу не отдаётся; маппинг — `XxxResponse.from(entity)`.
5. Фича вызывает сервис другой фичи, но не её репозиторий.
6. Другой сервис — только через клиентский класс (`RestClient`), не из контроллера.
7. Время — только через бин `Clock` (зона `Asia/Bishkek`), чтобы тестировать планировщики.
8. Изменяемые бизнес-значения — только через `SettingService` (ADR 0006).
9. Деньги — `BigDecimal`, `HALF_UP`, считает только сервер.
10. Схема БД — только Flyway `V<номер>__<описание>.sql`; применённые миграции не правят.

## 8. Ошибки — ProblemDetail (RFC 9457)

Один `@RestControllerAdvice` в каждом сервисе, ответ `application/problem+json`, тексты на языке
`Accept-Language` (KG — словарь `i18n/errors-kg.json`; тест `ErrorTextsCoverageTest` падает, если у нового
текста нет перевода).

```json
{
  "type": "/problems/validation",
  "title": "Ошибка в данных",
  "status": 400,
  "detail": "Проверьте поля формы",
  "instance": "/api/orders",
  "requestId": "8df5aa47-28a3-45be-98ff-9123179501cd",
  "errors": [{ "field": "phone", "message": "Телефон в формате +996XXXXXXXXX" }]
}
```

| Код | Когда |
|---|---|
| 400 | Bean Validation, кривой JSON, бизнес-проверка данных (модификаторы не по правилам, время вне часов работы) |
| 401 | нет входа, токен истёк или подделан |
| 403 | нет роли, чужая точка или зал, нет `X-Internal-Key`, неверная HMAC-подпись, самозаказ по QR выключен |
| 404 | нет объекта (в т. ч. неизвестный токен) |
| 409 | запрещённый переход статуса, дубль, `@Version` (объект уже изменил другой), пересечение брони (`EXCLUDE`), лимит неоплаченных, выдача неоплаченного |
| 413 | файл больше 10 МБ (фото 5–10 МБ и не картинка — 400) |
| 429 | превышен rate limit |
| 503 | core недоступен при расчёте заказа; Telegram или Web Push не настроены |

## 9. Сквозные решения

| Тема | Решение |
|---|---|
| Конкурентность | `@Version` на всём, что меняет статус; `PESSIMISTIC_WRITE` на заказах, платежах банка, кассовой смене, визитах, столах и бронях; `EXCLUDE USING gist` для броней; `Idempotency-Key` |
| Время | `timestamptz`, зона `Asia/Bishkek`, рабочий день с 05:00 (`workday.start`) |
| Деньги | `numeric(10,2)` / `BigDecimal`, KGS |
| Языки | поля `*_kg` / `*_ru` (в JSON — `{"kg": "...", "ru": "..."}`), язык ответа по `Accept-Language`, язык заказа в `orders.lang` |
| Кэш | публичное меню в Caffeine на 10 минут, сброс при правке меню точки |
| Асинхронность | пулы `taskExecutor` (уведомления), `thumbnailExecutor` (миниатюры), `virtualThreadExecutor` (параллельные HTTP) |
| Уведомления | после коммита, асинхронно; падение Telegram не ломает смену статуса |
| Журнал | `audit_log` пишется в той же транзакции, что и действие |
