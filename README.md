# Food City — система заказа еды

Учебный проект (СРС, Java): система заказа еды для фуд-холла Food City (Бишкек) — три точки (KESE Чайкана,
Tez Tez Pizza, Напитки) и три этажа. С телефона гость может заказать доставку от 1000 сом или забронировать стол.
За столом QR открывает меню, заказ принимает официант. Самовывоз и предзаказ оформляют на кассе.
Интерфейс и меню — на кыргызском и русском.

> Черновик README (AT-16). Скриншоты (BG-09), тестовые аккаунты (BG-05) и итоги тестирования (BG-10) добавим,
> когда они будут готовы. Документы проекта — ТЗ, архитектура (C4, потоки), ADR, решения, описание каждой фичи и
> CHANGELOG — хранятся вне репозитория, в общей папке команды (решение 2026-12-21); описание фичи есть и в теле её PR.

## Возможности по ролям

| Роль | Что делает |
|---|---|
| Гость (без входа) | меню точек с комбо (фикс. цена, выбор в слотах, окно времени), одна корзина из всех точек, просмотр меню по QR за столом, доставка от 1000 сом, оплата через учебный банк по QR или на месте, статус заказа по секретной ссылке в реальном времени, бронь стола или зоны на любом этаже, Telegram-уведомления |
| Клиент (`CUSTOMER`) | всё, что гость, плюс история заказов, мои брони, отзывы `[Э2]` |
| Повар (`COOK`) | экран кухни своей точки: Новые → Готовятся → Готовы, время готовности, фильтр по цеху; стоп-лист блюд и вариантов одной кнопкой (`/stop-list`), в начале рабочего дня он сбрасывается сам |
| Менеджер точки (`VENUE_MANAGER`) | кухня своей точки; меню своей точки на KG/RU (`/manage/menu`): категории, блюда с фото и расписанием, модификаторы, комбо; стоп-лист; часы работы; повара своей точки; ответы на отзывы `[Э2]` |
| Официант (`WAITER`) | готовые заказы своего зала, «Подано», счёт стола по точкам, отметка оплаты, заказ за гостя |
| Кассир-оператор (`CASHIER`) | поиск заказов, оплата, отмена и возврат, заказ «с собой», брони на день |
| Админ (`ADMIN`) | точки и их часы работы, сотрудники, залы, зоны, столы и QR (PDF для печати), аналитика и CSV `[Э2]` |
| Табло в зале | номера «Готовится / Готово» без входа |

Сценарии целиком — ТЗ §5 (С1–С10). `[Э2]` — второй этап: часть этих фич ещё в ветках и PR.

## Архитектура

```
Браузер (React, PWA) ──/core──▶ core-service :8081 ──▶ core_db (PostgreSQL)
        │                       пользователи и JWT, точки, залы, столы, меню, бронь
        └──────────/order──▶ order-service :8082 ──▶ order_db (PostgreSQL)
                                заказы и подзаказы, кухня, касса, официант, оплата и учебный банк,
                                уведомления (WebSocket, Telegram, Web Push), отчёты
core ⇄ order: /internal/** по X-Internal-Key (расчёт корзины, предзаказ брони, депозит, рейтинг)
```

- Два сервиса, у каждого своя БД; JWT выдаёт core, order проверяет подпись тем же секретом (ADR 0002).
- Одна корзина → один заказ → подзаказы по точкам, у каждого свой статус и время готовки; цены и названия
  сохраняются снимком в заказе (ADR 0005).
- Оплата — интерфейс `PaymentProvider`: наличные/на месте и учебный банк с QR и HMAC-callback (ADR 0003).
- Расчёт корзины — в core (`POST /internal/quote`): цены и доплаты из БД, правила модификаторов, стоп-лист,
  расписание блюд и часы работы точек на момент заказа (у предзаказа — его время). Комбо раскладывается на блюда по
  цехам: цена комбо у первого блюда, у всех — название комбо.
- Бронь без пересечений на уровне БД: `EXCLUDE USING gist` (ADR 0004). Все «временные» значения — в настройках,
  не в коде (ADR 0006).

Подробно — документ архитектуры и ADR в папке документов; API — Swagger каждого сервиса (таблица ниже).

## Стек

Java 21, Spring Boot 3.5 (Web, Data JPA, Security + OAuth2 Resource Server, WebSocket/STOMP, Validation), PostgreSQL 16,
Flyway, springdoc-openapi, Actuator + Micrometer (Prometheus), Testcontainers, JaCoCo ≥ 70 %. Мониторинг: Prometheus + Grafana. Фронт: React 19, Vite, TypeScript, Tailwind, TanStack Query,
react-i18next (KG/RU), PWA; тесты — Vitest + Testing Library, e2e — Playwright. Деплой: Docker Compose + Caddy (HTTPS).

## Структура

```
core-service/   Spring Boot :8081 — пользователи, точки, залы, столы, меню, бронь (kg.foodcity.core)
order-service/  Spring Boot :8082 — заказы, кухня, касса, оплата, уведомления (kg.foodcity.order)
frontend/       React 19 + Vite + TypeScript, PWA (эталонный экран — src/features/menu)
seed/           демо-данные меню
monitoring/     Prometheus (prometheus.yml) и Grafana: источник данных и дашборд подключаются из файлов
```

Эталон модуля для копирования — `core-service/src/main/java/kg/foodcity/core/venue`.

## Сборка и тесты

Нужны JDK 21, Maven 3.8+ и Docker (тесты поднимают PostgreSQL 16 через Testcontainers).

```bash
cd core-service && mvn verify    # то же для order-service
```

`mvn verify` прогоняет тесты и проверяет покрытие JaCoCo ≥ 70 % (отчёт: `target/site/jacoco/index.html`).
Если по умолчанию стоит другая Java: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 mvn verify`.

## Запуск через Docker

```bash
cp .env.example .env            # заменить change-me на свои значения
docker compose up --build       # обе БД, оба сервиса, фронт на http://localhost:5173
```

Первый админ создаётся при старте core из `ADMIN_PHONE` / `ADMIN_PASSWORD` в `.env` (если админа ещё нет); остальных сотрудников он заводит в «Админка → Сотрудники» (`/staff/login` → `/admin`).

Переменные `.env` (образец и пояснения — `.env.example`):

| Переменная | Зачем |
|---|---|
| `CORE_DB_*`, `ORDER_DB_*` | подключение каждого сервиса к своей БД |
| `JWT_SECRET` | подпись токенов, общий для обоих сервисов, не короче 32 символов |
| `INTERNAL_KEY` | ключ вызовов `/internal/**` между сервисами |
| `BANK_HMAC_SECRET` | подпись callback учебного банка |
| `ADMIN_PHONE`, `ADMIN_PASSWORD` | первый админ |
| `TELEGRAM_BOT_TOKEN`, `TELEGRAM_BOT_USERNAME` | Telegram-бот; пусто — бот выключен |
| `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY` | Web Push `[Э2]`; пусто — выключен |
| `CORE_URL`, `ORDER_URL`, `FRONTEND_ORIGIN` | адреса сервисов и сайта |
| `SITE_ADDRESS` | адрес сайта для Caddy в проде (`<ip>.sslip.io`) |
| `GRAFANA_ADMIN_PASSWORD` | пароль `admin` в Grafana; локально можно не задавать (будет `admin`), на проде обязателен |

Swagger и healthcheck — по тем же адресам, что в таблице ниже. Остановить: `docker compose down` (данные БД остаются в volume).

## Локальный запуск

```bash
cp .env.example .env    # заменить change-me на свои значения
docker run -d --name core-db  -e POSTGRES_DB=core_db  -e POSTGRES_USER=foodcity -e POSTGRES_PASSWORD=<пароль> -p 5432:5432 postgres:16
docker run -d --name order-db -e POSTGRES_DB=order_db -e POSTGRES_USER=foodcity -e POSTGRES_PASSWORD=<пароль> -p 5433:5432 postgres:16
cd core-service && mvn spring-boot:run     # во втором терминале: cd order-service && mvn spring-boot:run
```

`<пароль>` — тот же, что `CORE_DB_PASSWORD` / `ORDER_DB_PASSWORD` в `.env`.
Запускайте сервис из его папки: он читает `../.env` относительно неё. Таблицы создаёт Flyway при старте.

| | core-service | order-service |
|---|---|---|
| Swagger UI | http://localhost:8081/swagger-ui.html | http://localhost:8082/swagger-ui.html |
| Healthcheck | http://localhost:8081/actuator/health/readiness | http://localhost:8082/actuator/health/readiness |

В `docker compose up` ещё Grafana — http://localhost:3000 (дашборд «Food City — сервисы и заказы») и Prometheus — http://localhost:9090.

## Мониторинг и логи

| Адрес | Кому | Что |
|---|---|---|
| `/actuator/health`, `/health/liveness`, `/health/readiness` | всем | UP/DOWN; подробности (БД, диск, соседний сервис с временем ответа) — только с токеном `ADMIN` |
| `/actuator/info` | `ADMIN` | версия и время сборки (`build-info`), версия Java |
| `/actuator/metrics`, `/actuator/metrics/{имя}` | `ADMIN` | все метрики |
| `/actuator/prometheus` | Prometheus внутри сети Compose | метрики в формате Prometheus; на проде снаружи 404 (Caddy) |

Свои метрики (Micrometer): `foodcity.orders.created` (Counter, теги `type` и `source`), `foodcity.orders.rejected`
(Counter, тег `reason` — код ошибки), `foodcity.orders.active` (Gauge), `foodcity.core.requests` и
`foodcity.order.requests` (Timer вызовов между сервисами, тег `outcome`). Время ответа HTTP пишется гистограммой —
из неё дашборд считает 95-й процентиль. Readiness не зависит от соседнего сервиса: упал core — order всё равно готов.

Каждый запрос получает `X-Request-Id` (свой или из заголовка клиента): он есть в каждой строке лога, в заголовке
ответа, в поле `requestId` любой ошибки ProblemDetail и передаётся соседнему сервису. После ответа — одна строка лога:
метод, шаблон пути (не сам адрес: в адресах гостя секретные токены), код, время, id пользователя.

Профили: `dev` (compose.yaml) — SQL и подробный лог; `prod` (compose.prod.yaml) — лог в JSON (ECS), INFO, Swagger
закрыт. При остановке сервис доделывает начатые запросы до 20 с (`server.shutdown=graceful`). Образы собираются
слоями Spring Boot и запускаются не от root (uid 10001).

## Параметры приложения

Все параметры `app.*` каждого сервиса собраны в `AppProperties` (`common/config`) и проверяются при старте. Если в `.env`
не задан или неверен обязательный параметр (короткий `JWT_SECRET`, `ORDER_URL` без `http://` и т. п.), сервис не
стартует и пишет в лог, какой именно.

## Список заказов

`GET /order/api/admin/orders` — все заказы с фильтрами (точка, статус, тип, канал, дни, номер, последние цифры
телефона) и страницами; раздел «Заказы» в админке. Менеджер видит только свою точку (`/manage/orders`): чужая
`venueId` или запрос без неё — 403 (`@PreAuthorize` с проверкой владельца).

## Фоновые задачи и повторы

- **Пулы** (`AsyncConfig`): `taskExecutor` — `@Async` уведомлений и отмен в order; `thumbnailExecutor` — один поток для
  сжатия фото; `virtualThreadExecutor` — виртуальные потоки для параллельных HTTP-вызовов.
- **Планировщик броней** раз в минуту возвращает депозиты и отменяет предзаказы в order параллельно
  (`CompletableFuture` на виртуальных потоках, не больше 8 сразу, у каждого вызова предел 10 с); сбой одной брони не
  мешает остальным, время запуска — в логе.
- **Миниатюры фото**: после загрузки фото блюда core в фоне делает копию шириной 200 px рядом с фото
  (`x.small.jpg`). `GET /core/files/...?size=small` отдаёт её, а пока её нет — 302 на само фото. При старте копии
  досоздаются для старых фото. Меню гостя показывает в строке именно копию.
- **Кэш меню** — Caffeine, запись живёт 10 минут (и сбрасывается сразу после правки меню).
- **Повторы**: order повторяет вызовы core (`quote`, стол по QR) до 3 раз с паузой 200 → 400 мс, только при 5xx и
  тайм-ауте; ответ 4xx не повторяется. Попытки кончились — 503.

## Фронт

Нужен Node 22+. Сервисы должны работать на 8081 и 8082: Vite проксирует `/core` и `/order` на них.

```bash
cd frontend
npm ci
npm run dev      # http://localhost:5173
npm test         # Vitest + Testing Library
npm run build    # проверка типов и сборка в dist/
```

```bash
npx playwright install chromium   # один раз: браузер для e2e
npm run e2e                       # Playwright: главная и меню, путь гостя по QR, комбо, меню менеджера, стоп-лист повара; бэкенд мокается (page.route)
```

Если Chromium не скачивается, а Google Chrome установлен: `PW_CHANNEL=chrome npm run e2e`.

Типы API генерируются из OpenAPI: `OPENAPI_DIR=<папка со спекой> npm run api:types` → `src/api/core.d.ts`;
для order: `npx openapi-typescript <папка со спекой>/order.yaml -o src/api/order.d.ts`.

## Деплой на VPS

Нужен VPS с Docker (Compose 2.24+) и открытыми портами 80 и 443. Домен не покупаем: `<ip>.sslip.io` сам указывает на IP сервера.

```bash
git clone <репозиторий> food-city && cd food-city
cp .env.example .env    # change-me → случайные строки (openssl rand -base64 48), SITE_ADDRESS=<ip>.sslip.io
docker compose -f compose.yaml -f compose.prod.yaml up -d --build
```

`compose.prod.yaml` — надстройка над `compose.yaml`: наружу открыт только Caddy (80/443), у сервисов и баз портов нет, у всех `restart: unless-stopped` и healthcheck.
Caddy (`Caddyfile`) сам получает сертификат Let's Encrypt и раскладывает запросы:

| Путь | Куда |
|---|---|
| `/core/*` | core-service:8081, префикс `/core` срезается (фото — `/core/files/**`) |
| `/order/*` | order-service:8082, префикс срезается; WebSocket `/order/ws` тоже здесь |
| `/core/internal/*`, `/order/internal/*` | 404: межсервисные вызовы только внутри сети Compose |
| `/core/actuator/prometheus`, `/order/actuator/prometheus` | 404: метрики забирает Prometheus внутри сети |
| `/grafana/*` | Grafana, вход `admin` / `GRAFANA_ADMIN_PASSWORD` |
| всё остальное | frontend (nginx со сборкой React) |

Проверка: `curl https://<ip>.sslip.io/core/actuator/health/readiness` → `{"status":"UP"}`, `curl -i https://<ip>.sslip.io/core/internal/quote` → 404.

Обновление с версии, где сервисы работали от root: том фото принадлежит root, а core теперь пишет от uid 10001 —
один раз после выкатки: `docker compose -f compose.yaml -f compose.prod.yaml exec -u root core-service chown -R app:app /app/files`.
Логи: `docker compose -f compose.yaml -f compose.prod.yaml logs -f caddy`. Фото блюд лежат в volume `core-files`, сертификаты — в `caddy-data`.

Проверка прода на своей машине: `SITE_ADDRESS=localhost` в `.env`, тогда сертификат выдаёт внутренний CA Caddy (`curl -k https://localhost/...`).

### Запасной вариант: cloudflared

Если VPS нет или порты 80/443 закрыты, временный HTTPS-адрес даёт Cloudflare Tunnel (аккаунт не нужен, адрес меняется при каждом запуске).

1. Поднять систему обычным `docker compose up --build` (фронт на http://localhost:5173, nginx внутри уже проксирует `/core` и `/order`).
2. Установить `cloudflared` ([инструкция Cloudflare](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/downloads/)) и запустить:
   ```bash
   cloudflared tunnel --url http://localhost:5173
   ```
3. Открыть адрес `https://<слова>.trycloudflare.com` из вывода команды.

В этом режиме Caddy нет: `/core/internal/**` и `/order/internal/**` закрывает (404) nginx фронта, а Swagger и `/actuator/health` открыты так же, как на VPS. Держите туннель только на время показа.

### Бэкапы и восстановление

`ops/backup-db.sh` (запуск из корня репозитория на сервере) снимает обе БД (`pg_dump -Fc`) и фото блюд в
`/var/backups/food-city/<дата>`, сразу проверяет каждый дамп (`pg_restore --list`) и удаляет копии старше 14 дней
(`BACKUP_DIR`, `KEEP_DAYS` — переменные окружения). Пароли скрипту не нужны.

Ежедневно в 05:30 по Бишкеку (после смены рабочего дня в 05:00), cron пользователя на сервере. Часы сервера — UTC,
поэтому 23:30 UTC (так стоит на прод-сервере с 27.12):

```
30 23 * * * cd $HOME/food-city && BACKUP_DIR=$HOME/backups/food-city ops/backup-db.sh >> $HOME/food-city-backup.log 2>&1
```

Восстановление БД из дампа (сервисы остановлены, пример для core):

```bash
docker compose -f compose.yaml -f compose.prod.yaml stop core-service
docker compose -f compose.yaml -f compose.prod.yaml exec -T core-db sh -c 'dropdb -U "$POSTGRES_USER" core_db && createdb -U "$POSTGRES_USER" core_db'
docker compose -f compose.yaml -f compose.prod.yaml exec -T core-db sh -c 'pg_restore -U "$POSTGRES_USER" -d core_db --no-owner' < /var/backups/food-city/<дата>/core_db.dump
docker compose -f compose.yaml -f compose.prod.yaml start core-service
```

Фото: `docker compose ... exec -T core-service tar -C /app/files -xf - < core-files.tar`.
⚠ Копии лежат на том же сервере: хранение вне сервера — после решения владельца (ТЗ v1.0 §7).

## Тестовые аккаунты

Будут после BG-05: по аккаунту каждой роли на стенде. Пароли в README не пишем — их выдаёт админ стенда.

## Скриншоты

Будут после BG-09.

## Команда

| Участник | Что делал |
|---|---|
| Атамбек | архитектура и ТЗ, order-service (заказы, кухня, касса, оплата и учебный банк, уведомления, отчёты), бронь в core, фронтенд, деплой, ревью |
| Бекболот | модули core: залы и столы с QR, категории и блюда, модификаторы, публичное меню и поиск |
| Бегимай | меню Food City из фото в таблицу KG/RU, тест-кейсы всех сценариев и прав ролей, тестирование |

Задачи и статусы — доска в Notion; правила работы — страница «Правила команды» там же.
