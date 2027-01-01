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

## Алерты

Два уровня: Grafana видит сервисы изнутри, GitHub Actions — сайт снаружи (если упала вся ВМ, Grafana молчит вместе с ней).

| Правило | Где | Когда срабатывает |
|---|---|---|
| Сервис не отвечает | Grafana | core или order 2 минуты не отдаёт метрики (`up` = 0) |
| Много ошибок 5xx | Grafana | 5 минут больше 5% ответов — 5xx и их не меньше 5 |
| Запросы ждут соединение с БД | Grafana | 5 минут есть очередь за соединением Hikari |
| Мало места на диске | Grafana | свободно меньше 15% 10 минут |
| Uptime | GitHub Actions, раз в 10 минут | не открывается сайт или readiness core/order; сертификату меньше 14 дней |

Правила — `monitoring/grafana/provisioning/alerting/alerts.yml`, читаются при старте Grafana; сработавшие видно в
Grafana → Alerting. Уведомления — в Telegram, тот же бот, что у гостей (@foodcity_kg_orders_bot):

1. Написать боту любое сообщение со своего аккаунта — по нему скрипт найдёт id чата для алертов.
2. `ops/telegram-connect.sh` — спросит токен из @BotFather (ввод скрыт) и сам: проверит его, найдёт чат, запишет на
   сервере `TELEGRAM_BOT_TOKEN`, `TELEGRAM_BOT_USERNAME`, `ALERT_TELEGRAM_BOT_TOKEN`, `ALERT_TELEGRAM_CHAT_ID`
   (с копией `.env`), пересоздаст order-service, core-service и grafana, положит секреты для Uptime в репозиторий
   и пришлёт в чат «бот подключён». Запросы к Bot API идут с сервера: `api.telegram.org` доступен не из всякой сети.

Без этого красный запуск Uptime приходит только письмом GitHub, а алерты Grafana видны только в Grafana.

### Бот для гостей

| Команда | Что делает |
|---|---|
| `/start <токен>` | подписка на заказ или бронь (ссылка «Уведомления в Telegram» со страницы заказа или брони) |
| `/status` | статус заказов, на которые подписан чат, и число броней с уведомлениями |
| `/help` | список команд и как подписаться |
| `/stop` | отписка от всего |

Уведомления по заказу: принят (с временем готовности), готов, в пути, отменён, завершён; по брони — подтверждена и
напоминание. Под каждым уведомлением по заказу и в `/status` — кнопка «Открыть заказ» на страницу `/o/<токен>`
(только при https-адресе сайта). Меню команд бот выставляет сам при старте: русское и кыргызское (у кого Telegram
на кыргызском).

Профиль в @BotFather: описание и «о боте» на русском и кыргызском, аватар — знак FC, кнопка «Меню» открывает сайт,
добавление в группы выключено (бот только для личных уведомлений).

Проверено на локальном стенде: остановленный order-service через 2 минуты даёт «order-service не отвечает Prometheus».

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
