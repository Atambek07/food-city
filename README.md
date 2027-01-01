<p align="center"><img src="docs/assets/banner.png" alt="Food City — заказы, кухня, зал, касса, бронь и доставка фуд-холла в одной системе"></p>

<p align="center">
  <a href="https://github.com/Atambek07/food-city/actions/workflows/ci.yml"><img src="https://github.com/Atambek07/food-city/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI"></a>
  <a href="https://github.com/Atambek07/food-city/actions/workflows/e2e.yml"><img src="https://github.com/Atambek07/food-city/actions/workflows/e2e.yml/badge.svg?branch=main" alt="E2E"></a>
  <img src="https://img.shields.io/badge/Java-21-b07219?logo=openjdk&logoColor=white" alt="Java 21">
  <img src="https://img.shields.io/badge/Spring%20Boot-3.5-6db33f?logo=springboot&logoColor=white" alt="Spring Boot 3.5">
  <img src="https://img.shields.io/badge/React-19-149eca?logo=react&logoColor=white" alt="React 19">
  <img src="https://img.shields.io/badge/PostgreSQL-16-336791?logo=postgresql&logoColor=white" alt="PostgreSQL 16">
  <img src="https://img.shields.io/badge/Docker-Compose-2496ed?logo=docker&logoColor=white" alt="Docker Compose">
  <a href="LICENSE"><img src="https://img.shields.io/badge/%D0%BB%D0%B8%D1%86%D0%B5%D0%BD%D0%B7%D0%B8%D1%8F-%D0%B2%D1%81%D0%B5%20%D0%BF%D1%80%D0%B0%D0%B2%D0%B0%20%D0%B7%D0%B0%D1%89%D0%B8%D1%89%D0%B5%D0%BD%D1%8B-761e37" alt="Лицензия: все права защищены"></a>
</p>

<p align="center">
  <a href="https://foodcity-kg.denmarkeast.cloudapp.azure.com"><b>Открыть стенд</b></a> ·
  <a href="#-в-действии">В действии</a> ·
  <a href="#-быстрый-старт">Быстрый старт</a> ·
  <a href="docs/README.md">Документация</a> ·
  <a href="docs/api.md">API</a> ·
  <a href="CHANGELOG.md">Изменения</a>
</p>

# Food City — система ресторана для фуд-холла

Учебный проект (СРС, курс Java): единая система фуд-холла **Food City** в Бишкеке — самого большого халал
фуд-холла города, открытого круглосуточно. Три точки — **KESE Чайкана** (национальная кухня, 24/7),
**Tez Tez Pizza** (10:00–00:00) и **Напитки** (бар на каждом этаже) — на трёх этажах.

Гости, официанты, кухни, касса, администраторы, бронь и доставка работают с одними данными и видят изменения
в реальном времени. Интерфейс и меню — на **кыргызском и русском**.

- С телефона гость заказывает **доставку** (от 1000 сом, бесплатно) и **бронирует стол или зону**.
- За столом **QR** открывает меню, статус своих блюд и кнопки «Позвать официанта» и «Попросить счёт»;
  заказ принимает **официант**.
- Самовывоз, предзаказ и заказы Glovo / Яндекс оформляет **касса**.

**Стенд:** https://foodcity-kg.denmarkeast.cloudapp.azure.com (Azure, до конца января 2027).

| Меню гостя | Статус доставки | Экран кухни | Официант |
|---|---|---|---|
| ![Меню](docs/screenshots/guest-04-menu-kese.png) | ![Статус](docs/screenshots/guest-20-status-delivery.png) | ![Кухня](docs/screenshots/kitchen-01-board.png) | ![Официант](docs/screenshots/waiter-05-visit.png) |

| «Зал» администратора этажа | Касса |
|---|---|
| ![Зал](docs/screenshots/floor-01-hall.png) | ![Касса](docs/screenshots/cashier-04-order.png) |

---

## 🎬 В действии

**Повар принимает заказ — статус у гостя меняется сразу**, без перезагрузки (STOMP поверх WebSocket):

![Кухня и гость в реальном времени](docs/demo/demo-live.gif)

| Заказ и оплата через учебный банк | Бронь стола |
|---|---|
| <img src="docs/demo/demo-order.gif" width="300" alt="Заказ доставки и оплата"> | <img src="docs/demo/demo-booking.gif" width="300" alt="Бронь стола"> |

---

## 📑 Содержание

- [В действии](#-в-действии)
- [Возможности по ролям](#-возможности-по-ролям)
- [Быстрый старт](#-быстрый-старт)
- [Как это работает: сквозные сценарии](#-как-это-работает-сквозные-сценарии)
- [Telegram-бот](#-telegram-бот)
- [Экраны](#-экраны)
- [Архитектура](#-архитектура)
- [Стек](#-стек)
- [Структура репозитория](#-структура-репозитория)
- [Тесты](#-тесты)
- [Мониторинг и API](#-мониторинг-и-api)
- [Документация](#-документация)
- [Команда](#-команда)
- [Лицензия](#-лицензия)

## 👥 Возможности по ролям

| Роль | Код | Что делает | Руководство |
|---|---|---|---|
| Гость (без входа) | — | меню трёх точек, комбо, одна корзина на все точки, доставка с оплатой через учебный банк или наличными, живой статус по ссылке, бронь стола или зоны с депозитом, QR за столом: статус блюд, вызов официанта, счёт | [guest.md](docs/user-guide/guest.md) |
| Клиент | `CUSTOMER` | всё, что гость, плюс история заказов и броней, отзывы, личные уведомления | [guest.md](docs/user-guide/guest.md#9-вход-регистрация-личный-кабинет) |
| Повар / бармен | `COOK` | экран кухни своей точки: Новые → Готовятся → Готовы, время готовности, задержка с причиной, откат, фильтр по цеху; стоп-лист, который сам сбрасывается утром | [kitchen.md](docs/user-guide/kitchen.md) |
| Менеджер точки | `VENUE_MANAGER` | меню своей точки KG/RU: категории, блюда с фото и расписанием, модификаторы, комбо; часы работы, повара, заказы, отчёты с CSV, ответы на отзывы | [manager.md](docs/user-guide/manager.md) |
| Официант | `WAITER` | смена, столы своего зала, заказ за гостя по курсам, «К подаче», оплата стола целиком или частями, передача, пересадка и объединение столов, вызовы гостей | [waiter.md](docs/user-guide/waiter.md) |
| Кассир-оператор | `CASHIER` | кассовая смена, поиск заказов, оплата, отмена и возврат, «с собой» и предзаказ, внешние заказы Glovo / Яндекс, доставка и курьеры, брони на день | [cashier.md](docs/user-guide/cashier.md) |
| Администратор этажа | `FLOOR_ADMIN` | экран «Зал» своего этажа: план столов, предупреждения, брони на 2 часа, поручения сотрудникам | [floor.md](docs/user-guide/floor.md) |
| Администратор | `ADMIN` | точки, сотрудники, залы и редактор планировки, зоны, столы и QR в PDF, назначения официантов, все заказы, аналитика и CSV, модерация отзывов, «Зал» любого этажа | [admin.md](docs/user-guide/admin.md) |
| Табло в зале | — | номера «Готовится / Готово» на ТВ без входа | [kitchen.md](docs/user-guide/kitchen.md#табло-выдачи) |

Полная матрица прав — [docs/roles.md](docs/roles.md).

## 🚀 Быстрый старт

Нужен Docker с Compose 2.24+.

```bash
cp .env.example .env
```

В `.env` замените все `change-me`: секреты — случайные строки не короче 32 символов (`openssl rand -base64 48`),
`ADMIN_PHONE` / `ADMIN_PASSWORD` — первый админ. Затем:

```bash
docker compose up --build
```

| Адрес | Что |
|---|---|
| http://localhost:5173 | сайт гостя |
| http://localhost:5173/staff/login | вход сотрудников (первый админ — из `.env`) |
| http://localhost:8081/swagger-ui.html, http://localhost:8082/swagger-ui.html | Swagger core и order |
| http://localhost:3000 | Grafana, дашборд «Food City — сервисы и заказы» |

При старте загружается демо-меню трёх точек (263 блюда с фото-примерами) и демо-этажи со столами.
Остальных сотрудников админ заводит в «Админка → Сотрудники». Пароли тестовых аккаунтов в репозиторий не
кладём — их выдаёт админ стенда.

Разработка без Docker, прод на VPS с HTTPS, Cloudflare Tunnel — [docs/deployment.md](docs/deployment.md).

## 🔄 Как это работает: сквозные сценарии

### Заказ за столом

1. Официант начинает смену и **открывает стол** 1-01 → **добавляет заказ**: плов из KESE и чай из бара.
2. Заказ делится на **подзаказы по точкам**; каждая кухня видит свою часть и нажимает «Принять» с временем готовности.
3. Гость по **QR на столе** видит статус каждого блюда и может позвать официанта или попросить счёт.
4. Кухня нажимает «Готово» → у официанта на вкладке «К подаче» — «готово, стол 1-01» → «Подано».
5. Оплата стола целиком или частями (наличные, карта, QR) → «Гости ушли» → «Стол убран».

| Официант: стол | Кухня | Гость за столом | Официант: к подаче |
|---|---|---|---|
| ![Визит стола](docs/screenshots/waiter-05-visit.png) | ![Кухня](docs/screenshots/kitchen-01-board.png) | ![Гость за столом](docs/screenshots/guest-25-table-qr.png) | ![К подаче](docs/screenshots/waiter-03-ready.png) |

### Доставка с онлайн-оплатой

1. Гость собирает **одну корзину** из трёх точек; сервер пересчитывает цены, стоп-лист и часы работы.
2. Оформление: адрес, телефон, «Онлайн — QR банка» → страница оплаты с QR.
3. **Учебный банк** (имитация внешнего банка) → «Оплатить» → callback с подписью HMAC-SHA256 → заказ оплачен.
4. Кухни готовят → касса назначает курьера → гость видит «Курьер в пути» и кнопку «Позвонить» → «Доставлено».

| Корзина | Оформление | Оплата | Учебный банк | Статус |
|---|---|---|---|---|
| ![Корзина](docs/screenshots/guest-12-cart.png) | ![Оформление](docs/screenshots/guest-13-checkout.png) | ![Оплата](docs/screenshots/guest-14-pay.png) | ![Учебный банк](docs/screenshots/guest-15-bank.png) | ![Доставлено](docs/screenshots/guest-21-status-completed.png) |

### Бронь с депозитом

1. Гость выбирает этаж, дату, гостей, длительность и время → свободные столы и зоны.
2. От 8 гостей или для зоны — депозит 500 сом × гостей через учебный банк.
3. Кассир подтверждает бронь → «Гости пришли»; без отметки через 30 минут — «Не пришли».
4. Две брони одного стола на одно время невозможны даже при гонке: `EXCLUDE USING gist` в PostgreSQL.

| Шаг 1 | Шаг 2 | Бронь ждёт депозит | Касса: брони на день |
|---|---|---|---|
| ![Бронь, шаг 1](docs/screenshots/guest-16-booking.png) | ![Бронь, шаг 2](docs/screenshots/guest-17-booking-places.png) | ![Депозит](docs/screenshots/guest-19-reservation-deposit.png) | ![Брони на кассе](docs/screenshots/cashier-03-bookings.png) |

Все статусы, переходы и правила — [docs/business-logic.md](docs/business-logic.md).

## 🤖 Telegram-бот

[@foodcity_kg_orders_bot](https://t.me/foodcity_kg_orders_bot) — уведомления гостю о заказе и брони на кыргызском
и русском, без регистрации: на странице заказа или брони кнопка «Уведомления в Telegram» открывает бота с секретным
токеном, и чат подписывается только на этот заказ.

<img src="docs/screenshots/telegram-01-bot.png" alt="Профиль бота: описание на двух языках и кнопка «Меню»" width="480" align="right">

**Уведомления**

| Событие | Текст (RU) |
|---|---|
| подзаказ принят | «Заказ F-0012: KESE Чайкана — заказ принят, будет готов примерно через 15 мин.» |
| готов | «…готово! Заберите на выдаче» или «Официант скоро принесёт к столу» |
| доставка в пути | «Заказ F-0012 в пути: курьер уже везёт его.» |
| заказ отменён / завершён | «Заказ F-0012 отменён…» / «…завершён. Спасибо, что выбрали Food City!» |
| бронь | подтверждена; напоминание перед визитом |

Под каждым уведомлением по заказу — кнопка **«Открыть заказ»** на его живую страницу.

<img src="docs/screenshots/telegram-02-order.png" alt="Подписка на заказ, /status с кнопкой и уведомление об отмене" width="420">

**Команды** (меню на языке Telegram гостя: русском или кыргызском)

| Команда | Что делает |
|---|---|
| `/status` | все заказы чата со статусом и кнопками + сколько броней с уведомлениями |
| `/help` | команды и как подписаться |
| `/stop` | отписаться от всего |
| кнопка «Меню» | открывает сайт с меню прямо в Telegram |

**Надёжность.** Отправка — после коммита, в отдельном пуле: медленный Telegram не задерживает и не откатывает смену
статуса. Повторы не дублируются, гость заблокировал бота — подписки удаляются, в логах нет токена и полного
`chat_id`, не больше 20 подписок на чат, старые подписки чистятся по расписанию. Без `TELEGRAM_BOT_TOKEN` сервис
работает, кнопка отвечает «недоступно».

**Алерты прода** приходят тем же ботом владельцу: сервис не отвечает, всплеск 5xx, очередь к базе, мало места на
диске (Grafana), сайт недоступен или сертификат скоро истечёт (внешняя проверка раз в 10 минут).
Подключение — `ops/telegram-connect.sh`, подробно — [docs/operations.md](docs/operations.md#алерты).

<br clear="right">

## 📱 Экраны

### Гость

| Главная | Главная (KG) | Карточка блюда | Комбо |
|---|---|---|---|
| ![Главная](docs/screenshots/guest-01-home.png) | ![Главная KG](docs/screenshots/guest-02-home-kg.png) | ![Блюдо с добавками](docs/screenshots/guest-08b-dish-modifiers.png) | ![Комбо](docs/screenshots/guest-11-combo-sheet.png) |

| Поиск | Бронь ждёт подтверждения | Кабинет клиента | Вход |
|---|---|---|---|
| ![Поиск](docs/screenshots/guest-07-menu-search.png) | ![Бронь](docs/screenshots/guest-18-reservation.png) | ![Кабинет](docs/screenshots/guest-32-me.png) | ![Вход](docs/screenshots/guest-30-login.png) |

Планшет-меню в зале:

![Планшет-меню](docs/screenshots/guest-26-tablet.png)

### Персонал

| Стоп-лист | «Зал» администратора |
|---|---|
| ![Стоп-лист](docs/screenshots/kitchen-03-stop-list.png) | ![Зал](docs/screenshots/floor-02-admin.png) |

| Менеджер: блюда | Менеджер: форма блюда |
|---|---|
| ![Блюда](docs/screenshots/manager-02-dishes.png) | ![Форма блюда](docs/screenshots/manager-11-dish-form.png) |

| Админ: сотрудники | Админ: планировка зала |
|---|---|
| ![Сотрудники](docs/screenshots/admin-02-users.png) | ![Планировка](docs/screenshots/admin-10-layout.png) |

| Касса: доставка | Касса: внешний заказ |
|---|---|
| ![Доставка](docs/screenshots/cashier-02-delivery.png) | ![Внешний заказ](docs/screenshots/cashier-06-external.png) |

Табло выдачи на ТВ:

![Табло](docs/screenshots/board-01-tv.png)

Все 70+ скриншотов с описанием каждого экрана — в [руководствах](docs/README.md#для-пользователей-как-работать-с-системой).

## 🧱 Архитектура

```
Браузер (React SPA, PWA)
   │  /core/*  REST + JWT                      /order/*  REST + JWT, /order/ws STOMP
   ▼                                             ▼
core-service :8081  ◀── /internal/** + X-Internal-Key ──▶  order-service :8082
пользователи и JWT, точки, часы,                          заказы и подзаказы, кухня, официант, визиты,
залы, столы и QR, меню, модификаторы,                     касса и смены, доставка, оплата + учебный банк,
комбо, стоп-лист, бронь, фото                             отзывы, уведомления, «Зал», отчёты
   │                                                       │
core_db (PostgreSQL 16)                                   order_db (PostgreSQL 16)
```

- **Два сервиса, у каждого своя БД** (ADR 0001). JWT выдаёт core, order проверяет подпись тем же секретом (ADR 0002).
- **Одна корзина → один заказ → подзаказы по точкам**, у каждого свой статус и время. Цены и названия
  сохраняются **снимком** в заказе (ADR 0005), поэтому при падении core кухня и касса работают.
- **Оплата** — интерфейс `PaymentProvider`: на месте и учебный банк с QR и HMAC-callback (ADR 0003).
- **Бронь без пересечений на уровне БД** — `EXCLUDE USING gist` (ADR 0004).
- **Бизнес-значения** (сроки, суммы, пороги) — в таблице `setting`, не в коде (ADR 0006).
- **Реальное время** — STOMP после коммита транзакции: кухня, официант, касса, зал, табло, гость.
- На проде впереди **Caddy**: HTTPS, маршруты `/core` и `/order`, закрывает `/internal/**`, заголовки безопасности.

Подробно — [docs/architecture.md](docs/architecture.md).

## 🧰 Стек

| Слой | Технологии |
|---|---|
| Backend | Java 21, Spring Boot 3.5 (Web, Data JPA, Security + OAuth2 Resource Server, WebSocket/STOMP, Validation, Actuator, Cache), PostgreSQL 16, Flyway, springdoc-openapi, Micrometer, Caffeine, spring-retry |
| Frontend | React 19, Vite, TypeScript, Tailwind 4, TanStack Query, Zustand, react-i18next (KG/RU), STOMP, PWA |
| Тесты | JUnit 5, Mockito, MockMvc, Testcontainers, JaCoCo ≥ 70 %; Vitest + Testing Library; Playwright |
| Инфраструктура | Docker Compose, Caddy (HTTPS), nginx, Prometheus, Grafana, GitHub Actions |

## 📂 Структура репозитория

```
core-service/   Spring Boot :8081 — kg.foodcity.core (эталон модуля — venue/)
order-service/  Spring Boot :8082 — kg.foodcity.order
frontend/       React 19 + Vite + TypeScript, PWA
seed/           демо-меню трёх точек и фото-примеры блюд
monitoring/     Prometheus и Grafana (источник и дашборд из файлов)
ops/            бэкап БД и фото, забор бэкапов на свой компьютер
docs/           документация и скриншоты
compose.yaml    локальный стек · compose.prod.yaml + Caddyfile — прод
```

## ✅ Тесты

```bash
cd core-service && mvn verify
```

```bash
cd frontend && npm ci && npm test && npm run e2e
```

Около 540 тестов в core, 380 в order, 190 во фронте и 6 e2e-сценариев. `mvn verify` поднимает PostgreSQL через
Testcontainers и требует покрытие ≥ 70 %. CI (GitHub Actions) гоняет всё на каждый PR.
Подробно — [docs/testing.md](docs/testing.md).

## 📈 Мониторинг и API

| Grafana | Swagger (order-service) |
|---|---|
| ![Grafana](docs/screenshots/ops-01-grafana.png) | ![Swagger](docs/screenshots/ops-03-swagger-order.png) |

- Actuator: health (liveness / readiness), info и metrics (только ADMIN), Prometheus; свои метрики `foodcity.orders.*`.
- `X-Request-Id` в каждой строке лога, в ответе и в любой ошибке; JSON-логи на проде; graceful shutdown.
- Ошибки — ProblemDetail (RFC 9457) на кыргызском и русском.
- 191 операция API — [docs/api.md](docs/api.md); полные схемы — Swagger каждого сервиса.
- Алерты в Telegram: 4 правила Grafana и внешняя проверка сайта через GitHub Actions каждые 10 минут.

Подробно — [docs/operations.md](docs/operations.md).

## 📚 Документация

| Раздел | Что внутри |
|---|---|
| [Руководства по ролям](docs/README.md#для-пользователей-как-работать-с-системой) | гость, кухня, официант, касса, зал, менеджер, админ — со скриншотами |
| [Архитектура](docs/architecture.md) · [ADR](docs/adr/) | устройство системы и решения |
| [Бизнес-логика](docs/business-logic.md) | статусы и правила заказов, визитов, броней, оплаты |
| [Роли и права](docs/roles.md) | кто что может |
| [API](docs/api.md) · [БД](docs/database.md) | справочники, сгенерированные из кода |
| [Настройки](docs/settings.md) | `.env`, `app.*`, таблица `setting` |
| [Разработка](docs/development.md) · [Тестирование](docs/testing.md) | как устроен код и как его проверять |
| [Развёртывание](docs/deployment.md) · [Эксплуатация](docs/operations.md) | запуск, прод, мониторинг, бэкапы |
| [ЛР 3–10](docs/labs.md) | соответствие требованиям лабораторных работ |
| [Как вносить изменения](CONTRIBUTING.md) · [Безопасность](SECURITY.md) · [Изменения](CHANGELOG.md) | порядок работы, отчёт об уязвимости, история этапов |

## 🤝 Команда

| Участник | Что делал |
|---|---|
| Атамбек | архитектура и ТЗ, order-service (заказы, кухня, касса, оплата и учебный банк, уведомления, зал, отчёты), бронь в core, фронтенд, деплой, ревью |
| Бекболот | модули core: залы и столы с QR, категории и блюда, модификаторы, публичное меню и поиск, стоп-лист, часы работы, курьеры, баннеры, демо-меню |
| Бегимай | меню Food City из фото в таблицу KG/RU, тест-кейсы всех сценариев и прав ролей, тестирование |

## 📜 Лицензия

© 2026–2027 команда Food City (Атамбек, Бекболот, Бегимай). Все права защищены — см. [LICENSE](LICENSE).
Код открыт для просмотра и оценки учебной работы; копирование и использование — только с письменного
разрешения авторов. Название, меню и фирменный стиль Food City принадлежат заведению.
