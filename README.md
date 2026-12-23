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

```bash
npx playwright install chromium   # один раз: браузер для e2e
npm run e2e                       # Playwright: smoke главной и меню, бэкенд мокается (page.route)
```

Если Chromium не скачивается, а Google Chrome установлен: `PW_CHANNEL=chrome npm run e2e`.

Типы API генерируются из OpenAPI: `OPENAPI_DIR=<папка со спекой> npm run api:types` → `src/api/core.d.ts`.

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
| всё остальное | frontend (nginx со сборкой React) |

Проверка: `curl https://<ip>.sslip.io/core/actuator/health` → `{"status":"UP"}`, `curl -i https://<ip>.sslip.io/core/internal/quote` → 404.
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
