# Разработка

## Структура репозитория

```
food-city/
├── core-service/            Spring Boot :8081 — kg.foodcity.core
│   ├── src/main/java/...    пакеты по фичам (эталон — venue/)
│   ├── src/main/resources/  application.yml, db/migration (Flyway), i18n/errors-kg.json
│   ├── src/test/java/...    JUnit 5, Mockito, MockMvc, Testcontainers
│   └── Dockerfile           многоэтапный: Maven → слои Spring Boot → temurin:21-jre, uid 10001
├── order-service/           Spring Boot :8082 — kg.foodcity.order (та же структура)
├── frontend/                React 19 + Vite + TypeScript, PWA
│   ├── src/features/        экраны по фичам: home, menu, cart, checkout, pay, bank, status, booking,
│   │                        table, tablet, account, kitchen, waiter, cashier, floor, manage, admin, board, …
│   ├── src/api/             клиент REST, типы из OpenAPI (core.d.ts, order.d.ts), ProblemDetail
│   ├── src/ws/              STOMP-подписки (useStomp)
│   ├── src/stores/          Zustand: auth, cart, table, myOrders (persist в localStorage)
│   ├── src/i18n/            kg.json, ru.json
│   ├── e2e/                 Playwright
│   └── Dockerfile, nginx.conf
├── seed/                    демо-меню (menu/*.json) и фото-примеры блюд (photos/*.webp)
├── monitoring/              prometheus.yml, Grafana: источник и дашборд
├── ops/                     backup-db.sh, pull-backups.sh
├── docs/                    эта документация
├── compose.yaml             локальный стек
├── compose.prod.yaml        надстройка для прода (Caddy, prod-профиль)
├── Caddyfile                HTTPS и маршруты прода
├── PRODUCT.md, DESIGN.md    продукт и дизайн-система («Дасторкон и талон»)
└── .env.example             образец переменных
```

## Стек

| Слой | Технологии |
|---|---|
| Backend | Java 21, Spring Boot 3.5 (Web, Data JPA, Security + OAuth2 Resource Server, WebSocket/STOMP, Validation, Actuator, Cache), Flyway, PostgreSQL 16 (`btree_gist`), springdoc-openapi, Micrometer + Prometheus, Caffeine, spring-retry, Nimbus JOSE (JWT), PDFBox + ZXing (QR столов в PDF), imageio-webp (фото WebP), web-push, telegrambots |
| Тесты backend | JUnit 5, Mockito, MockMvc, `@WebMvcTest`, `@DataJpaTest`, Testcontainers (PostgreSQL), `MockRestServiceServer`, JaCoCo ≥ 70 % |
| Frontend | React 19, React Router 7, Vite 8, TypeScript 5.9, Tailwind 4, TanStack Query 5, Zustand 5, react-i18next, @stomp/stompjs, vite-plugin-pwa |
| Тесты фронта | Vitest + Testing Library, Playwright (e2e) |
| Инфраструктура | Docker Compose, Caddy, nginx, Prometheus, Grafana, GitHub Actions |

## Сборка

```bash
cd core-service && mvn verify
```

```bash
cd frontend && npm ci && npm run build
```

`mvn verify` — компиляция, все тесты (Testcontainers сам поднимет PostgreSQL в Docker) и проверка покрытия
JaCoCo ≥ 70 % (отчёт `target/site/jacoco/index.html`). `npm run build` — проверка типов (`tsc -b`) и сборка в `dist/`.

## Как добавить фичу в backend

1. Скопировать пакет-эталон `core-service/.../venue`: `Entity`, `Repository`, `Service`, `Controller`, `dto/`.
2. Миграция `src/main/resources/db/migration/V<следующий номер>__<описание>.sql`. Применённые миграции не
   правят — только новая. У core и order свои диапазоны номеров.
3. DTO — `record` с Bean Validation; тексты ошибок валидации — по-русски, и **перевод на кыргызский** в
   `src/main/resources/i18n/errors-kg.json` обоих сервисов (словарь `exact`, отсортированный, отступ 1).
   Без перевода падает `ErrorTextsCoverageTest`.
4. Контроллер — `@Tag` и `@Operation(summary = …)` для Swagger; права — в `SecurityConfig`
   (`requestMatchers`) и, если нужно владение, `@PreAuthorize("@ownershipGuard…")`.
5. Новое бизнес-значение — ключ в `SettingKey` + строка в `setting` миграцией, не константа в коде (ADR 0006).
6. Событие для экранов — публикация после коммита (`@TransactionalEventListener(AFTER_COMMIT)`) в нужный топик.
7. Тесты: сервис (Mockito или Testcontainers), контроллер (MockMvc), строка в `RoleMatrixTest`.

## Как добавить экран во frontend

1. Папка в `src/features/<фича>/`, страница `XxxPage.tsx`, тест `XxxPage.test.tsx` рядом.
2. Маршрут в `src/App.tsx`; для персонала — обёртка `<RequireRole roles={[...]}>` и путь в `features/staff/roles.ts`.
3. Запросы — TanStack Query через клиент `src/api`; ошибки показываются `problemText(error, t)`.
4. Тексты — только через `t('ключ')`, ключи в **обоих** `src/i18n/ru.json` и `kg.json`.
5. Живые данные — `useStomp(topic)` из `src/ws`.

Типы API генерируются из OpenAPI:

```bash
curl -s http://localhost:8082/v3/api-docs > /tmp/order.json && npx openapi-typescript /tmp/order.json -o src/api/order.d.ts
```

(для core — то же с портом 8081 и `src/api/core.d.ts`; скрипт `npm run api:types` читает спеку из `$OPENAPI_DIR/core.yaml`).

## Соглашения

- Пакеты по фичам, слои `Controller → Service → Repository` ([architecture.md](architecture.md#7-правила-слоёв)).
- Время только через бин `Clock` (`Asia/Bishkek`), деньги — `BigDecimal`.
- Секреты только в `.env`; в git — `.env.example`.
- Коммиты — Conventional Commits, описание по-русски: `feat(floor): предупреждение о просроченном поручении`,
  `fix(order): …`, `docs: …`. PR сливается squash-ом, заголовок в том же формате.
- Ветка на задачу (`feat/<код>-<кратко>`), PR в `main`; CI должен быть зелёным.

## CI (GitHub Actions)

| Workflow | Когда | Что |
|---|---|---|
| `.github/workflows/ci.yml` | каждый PR и push в `main` | `mvn -B verify` для core и order (матрица), фронт: `npm ci`, `npm run build`, `npm test` — обязательные проверки |
| `.github/workflows/e2e.yml` | каждый PR, вручную | Playwright в Chromium; при падении выкладывает трассы. Не обязателен для слияния |
