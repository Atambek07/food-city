# Food City — система заказа еды

Учебный проект (СРС, Java): сайт-заказ для фуд-холла Food City, Бишкек.
Два сервиса на Spring Boot (`core-service`, `order-service`) и фронтенд на React.

Полный README появится в конце проекта.

## Структура

```
core-service/   Spring Boot :8081 — пользователи, точки, залы, столы, меню, бронь (kg.foodcity.core)
order-service/  Spring Boot :8082 — заказы, кухня, касса, оплата, уведомления (kg.foodcity.order)
frontend/       React 19 + Vite + TypeScript, PWA (эталонный экран — src/features/menu)
seed/           демо-данные (пока пусто)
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

Первый админ создаётся при старте core из `ADMIN_PHONE` / `ADMIN_PASSWORD` в `.env` (если админа ещё нет); остальных сотрудников он заводит через `/api/admin/users`.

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
| Healthcheck | http://localhost:8081/actuator/health | http://localhost:8082/actuator/health |

## Фронт

Нужен Node 22+. Сервисы должны работать на 8081 и 8082: Vite проксирует `/core` и `/order` на них.

```bash
cd frontend
npm ci
npm run dev      # http://localhost:5173
npm test         # Vitest + Testing Library
npm run build    # проверка типов и сборка в dist/
```

Типы API генерируются из OpenAPI: `OPENAPI_DIR=<папка со спекой> npm run api:types` → `src/api/core.d.ts`.
