# Эксплуатация: мониторинг, логи, бэкапы

## Health и Actuator

| Адрес (у каждого сервиса) | Кому | Что |
|---|---|---|
| `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` | всем | UP / DOWN; детали (БД, диск, соседний сервис и время его ответа) — только с токеном `ADMIN` |
| `/actuator/info` | `ADMIN` | версия и время сборки (`build-info`), версия Java |
| `/actuator/metrics`, `/actuator/metrics/{имя}` | `ADMIN` | все метрики |
| `/actuator/prometheus` | Prometheus внутри сети Compose | метрики в формате Prometheus; на проде снаружи 404 |

Readiness не зависит от соседнего сервиса: упал core — order всё равно «готов» (кухня и касса работают).
Состояние соседа видно отдельным индикатором в деталях health. По readiness Compose решает, что контейнер
готов (`healthcheck`), от этого зависят Caddy и Prometheus.

## Метрики и Grafana

Prometheus (`monitoring/prometheus.yml`) забирает `/actuator/prometheus` обоих сервисов раз в 15 с и хранит
7 дней. Grafana подключает источник данных и дашборд из файлов (`monitoring/grafana/provisioning`,
`monitoring/grafana/dashboards/food-city.json`). Локально — http://localhost:3000, на проде — `/grafana/`.

![Дашборд Grafana](screenshots/ops-01-grafana.png)

Панели дашборда «Food City — сервисы и заказы» (11): запросов в секунду; время ответа, 95-й процентиль;
доля ответов 5xx; заказы в работе; заказов за 24 часа; заказы по типам и по источникам за час; отказы в
оформлении заказа за час; вызовы между сервисами (среднее время); память JVM (heap); сервисы доступны.

Свои метрики (Micrometer):

| Метрика | Тип | Теги | Что |
|---|---|---|---|
| `foodcity.orders.created` | Counter | `type`, `source` | создано заказов |
| `foodcity.orders.rejected` | Counter | `reason` (код ошибки) | отклонено при создании |
| `foodcity.orders.active` | Gauge | — | заказов в работе сейчас |
| `foodcity.core.requests` | Timer | `outcome` | вызовы order → core |
| `foodcity.order.requests` | Timer | `outcome` | вызовы core → order |
| `http.server.requests` | Timer + гистограмма | стандартные | из неё считается p95 |

> Локально без ключей Telegram и Web Push кнопки «Уведомления в Telegram» и подписка на push отвечают 503 —
> это видно на панели «Доля ответов 5xx» и не является ошибкой.

## Логи

- Каждый запрос получает `X-Request-Id` (свой или из заголовка клиента). Он есть в каждой строке лога
  (MDC), в заголовке ответа, в поле `requestId` любой ошибки ProblemDetail и передаётся соседнему сервису —
  один запрос гостя прослеживается через оба сервиса.
- После ответа — одна строка: метод, **шаблон** пути (не сам адрес: в адресах гостя секретные токены),
  код, время, id пользователя. Пример: `GET /api/orders/{token}/telegram-link 503 5 мс, пользователь -`.
- Профиль `dev` — текстовый лог и SQL; `prod` — JSON в формате ECS, уровень INFO.
- Остановка — graceful: сервис доделывает начатые запросы до 20 с.

```bash
docker compose -f compose.yaml -f compose.prod.yaml logs -f order-service
```

```bash
docker compose -f compose.yaml -f compose.prod.yaml logs order-service | grep <request-id>
```

## Бэкапы

`ops/backup-db.sh` (запускать из корня репозитория на сервере) снимает обе БД (`pg_dump -Fc`) и фото блюд
в `/var/backups/food-city/<дата>`, сразу проверяет каждый дамп (`pg_restore --list`) и удаляет копии старше
14 дней. Переменные: `BACKUP_DIR`, `KEEP_DAYS`. Пароли скрипту не нужны.

Ежедневно в 05:30 по Бишкеку (после смены рабочего дня в 05:00). Часы сервера в UTC, поэтому cron на 23:30:

```
30 23 * * * cd $HOME/food-city && BACKUP_DIR=$HOME/backups/food-city ops/backup-db.sh >> $HOME/food-city-backup.log 2>&1
```

Копия на свой компьютер: `FC_SSH=<user>@<ip> ops/pull-backups.sh` — делает свежий бэкап на сервере и забирает
все копии по rsync (права 700/600, без удаления старых).

Раз в неделю (воскресенье 04:00 UTC) cron чистит кэш сборки Docker:
`docker builder prune -af --filter until=168h`.

### Восстановление

Сервис остановлен, пример для core:

```bash
docker compose -f compose.yaml -f compose.prod.yaml stop core-service
```

```bash
docker compose -f compose.yaml -f compose.prod.yaml exec -T core-db sh -c 'dropdb -U "$POSTGRES_USER" core_db && createdb -U "$POSTGRES_USER" core_db'
```

```bash
docker compose -f compose.yaml -f compose.prod.yaml exec -T core-db sh -c 'pg_restore -U "$POSTGRES_USER" -d core_db --no-owner' < /var/backups/food-city/<дата>/core_db.dump
```

```bash
docker compose -f compose.yaml -f compose.prod.yaml start core-service
```

Фото: `docker compose ... exec -T core-service tar -C /app/files -xf - < core-files.tar`.

## Типовые проблемы

| Симптом | Причина | Что делать |
|---|---|---|
| Сервис не стартует, в логе `app.jwtSecret: size must be between 32…` | короткий или пустой секрет в `.env` | задать значение по правилам [settings.md](settings.md) |
| order не стартует: `INTERNAL_KEY`/`BANK_HMAC_SECRET` | осталось `change-me` или короче 32 | сгенерировать `openssl rand -base64 48` |
| Новый заказ → 503 | core недоступен (после 3 попыток) | `docker compose ps`, логи core; кухня и касса при этом работают |
| Официант: «не указан зал», повар: «не указана точка» | в учётной записи нет зала / точки | админка → Сотрудники → заполнить |
| Кнопка «Наличные» неактивна | нет открытой кассовой смены | кассир → «Открыть смену» |
| 429 на входе или брони | rate limit с одного IP (весь персонал за одним NAT) | подождать минуту; лимиты — `app.rate-limit.*` |
| Вход: «телефон заблокирован» | 10 неверных паролей | подождать 15 минут |
| Фото не сохраняются после обновления | том фото принадлежит root, сервис работает от uid 10001 | `exec -u root core-service chown -R app:app /app/files` |
| Изменения в `Caddyfile` не применились | Caddy читает файл при старте | `docker compose ... restart caddy` |
