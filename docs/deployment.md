# Запуск и развёртывание

Три способа: всё в Docker одной командой, сервисы из IDE/Maven для разработки, прод на VPS с HTTPS.

## Что нужно

| Для чего | Что |
|---|---|
| Всё в Docker | Docker 24+ с Compose 2.24+ |
| Разработка backend | JDK 21, Maven 3.8+, Docker (Testcontainers и БД) |
| Разработка фронта | Node 22+, npm |
| Прод | VPS с Docker, открытые порты 80 и 443 |

## 1. Всё в Docker (быстрый старт)

```bash
git clone <репозиторий> food-city && cd food-city
cp .env.example .env      # заменить все change-me на свои значения
docker compose up --build
```

Первая сборка — 5–10 минут (Maven и npm внутри образов). Дальше:

| Адрес | Что |
|---|---|
| http://localhost:5173 | сайт (nginx со сборкой React, проксирует `/core` и `/order`) |
| http://localhost:5173/staff/login | вход сотрудников; первый админ — `ADMIN_PHONE` / `ADMIN_PASSWORD` из `.env` |
| http://localhost:8081/swagger-ui.html | Swagger core-service |
| http://localhost:8082/swagger-ui.html | Swagger order-service |
| http://localhost:3000 | Grafana (`admin` / `GRAFANA_ADMIN_PASSWORD`), дашборд «Food City — сервисы и заказы» |
| http://localhost:9090 | Prometheus (только с этой машины) |

Что поднимается (`compose.yaml`):

| Контейнер | Образ | Порт наружу | Зачем |
|---|---|---|---|
| `core-db`, `order-db` | `postgres:16` | нет | по базе на сервис, тома `core-db-data`, `order-db-data` |
| `core-service` | сборка `./core-service` | 8081 | профили `demo-seed,dev`; том `core-files` для фото; `./seed` только на чтение |
| `order-service` | сборка `./order-service` | 8082 | профили `training-bank,dev` |
| `frontend` | сборка `./frontend` (nginx) | 5173 → 80 | статика и прокси |
| `prometheus` | `prom/prometheus:v3.2.1` | 127.0.0.1:9090 | метрики раз в 15 с, хранение 7 дней |
| `grafana` | `grafana/grafana:11.5.2` | 3000 | дашборд из `monitoring/grafana` |

Сервисы ждут свои БД (`condition: service_healthy`, `pg_isready`), сами готовы, когда
`/actuator/health/readiness` = UP. Таблицы создаёт Flyway при старте. Профиль `demo-seed` загружает меню
трёх точек (263 блюда с фото-примерами) и демо-этажи со столами.

Первые шаги после запуска:

1. Войти админом на `/staff/login` → «Сотрудники» → завести повара (точка), официанта (зал), кассира.
2. «Столы» → «Все QR (PDF)» — QR для столов; открыть `/t/<qrToken>` — страница гостя за столом.
3. Открыть `/` на телефоне или в режиме телефона в браузере — гостевой сайт.

Остановить: `docker compose down` (данные остаются в томах). Начать с чистой базы: `docker compose down -v`.

## 2. Разработка: сервисы из Maven, фронт из Vite

```bash
cp .env.example .env
docker run -d --name core-db  -e POSTGRES_DB=core_db  -e POSTGRES_USER=foodcity -e POSTGRES_PASSWORD=<пароль> -p 5432:5432 postgres:16
docker run -d --name order-db -e POSTGRES_DB=order_db -e POSTGRES_USER=foodcity -e POSTGRES_PASSWORD=<пароль> -p 5433:5432 postgres:16
```

`<пароль>` — тот же, что `CORE_DB_PASSWORD` / `ORDER_DB_PASSWORD` в `.env`. Затем в трёх терминалах:

```bash
cd core-service && mvn spring-boot:run
```

```bash
cd order-service && mvn spring-boot:run
```

```bash
cd frontend && npm ci && npm run dev
```

- Сервис запускается из своей папки: он читает `../.env` относительно неё.
- Если по умолчанию стоит другая Java: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 mvn spring-boot:run`.
- Vite (http://localhost:5173) проксирует `/core` → :8081 и `/order` → :8082 (включая WebSocket).
- Демо-меню в этом режиме: `SPRING_PROFILES_ACTIVE=demo-seed,dev mvn spring-boot:run` в core-service.

## 3. Прод на VPS

Домен не нужен: `<ip>.sslip.io` сам указывает на IP сервера, Caddy получает сертификат Let's Encrypt.

```bash
git clone <репозиторий> food-city && cd food-city
cp .env.example .env    # change-me → openssl rand -base64 48; SITE_ADDRESS=<ip>.sslip.io; GRAFANA_ADMIN_PASSWORD обязателен
docker compose -f compose.yaml -f compose.prod.yaml up -d --build
```

`compose.prod.yaml` — надстройка над `compose.yaml`:

- наружу открыт только **Caddy** (80/443); у сервисов, баз и Grafana портов нет;
- профиль `prod` (JSON-лог, INFO), Swagger закрыт (`SPRINGDOC_*`);
- `restart: unless-stopped` и healthcheck у всех;
- `FRONTEND_ORIGIN` = `https://$SITE_ADDRESS`.

Маршруты Caddy (`Caddyfile`):

| Путь | Куда |
|---|---|
| `/core/*` | core-service:8081, префикс срезается (фото — `/core/files/**`) |
| `/order/*` | order-service:8082, префикс срезается; WebSocket `/order/ws` |
| `/core/internal/*`, `/order/internal/*` | 404: межсервисные вызовы только внутри сети Compose |
| `/core/actuator/prometheus`, `/order/actuator/prometheus` | 404: метрики забирает Prometheus внутри сети |
| `/grafana/*` | Grafana |
| остальное | frontend |

Заголовки безопасности Caddy: HSTS, CSP (включая `wss://{host}`), `X-Frame-Options: DENY`, без `Server`.

Проверка:

```bash
curl https://<ip>.sslip.io/core/actuator/health/readiness
```

```bash
curl -i https://<ip>.sslip.io/core/internal/quote
```

Первая команда — `{"status":"UP"}`, вторая — `404`.

**Обновление:** `git pull` и та же команда `up -d --build`; перед выкаткой — бэкап
(см. [operations.md](operations.md#бэкапы)). Образы собираются слоями Spring Boot (`jarmode=tools`) и
запускаются не от root (uid 10001). При переходе с версии, где сервисы работали от root, один раз:
`docker compose -f compose.yaml -f compose.prod.yaml exec -u root core-service chown -R app:app /app/files`.

Проверка прода на своей машине: `SITE_ADDRESS=localhost` в `.env` — сертификат выдаст внутренний CA Caddy
(`curl -k https://localhost/...`).

Текущий стенд: Azure for Students, VM `Standard_B2als_v2` (2 vCPU, 4 ГБ), регион denmarkeast,
`https://foodcity-kg.denmarkeast.cloudapp.azure.com`.

## 4. Запасной вариант: Cloudflare Tunnel

Если VPS нет или порты закрыты — временный HTTPS-адрес без аккаунта (меняется при каждом запуске):

```bash
docker compose up --build
```

```bash
cloudflared tunnel --url http://localhost:5173
```

Открыть `https://<слова>.trycloudflare.com` из вывода. Caddy в этом режиме нет: `/internal/**` закрывает
nginx фронта. Держите туннель только на время показа.
