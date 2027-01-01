# Тестирование

| Набор | Инструменты | Объём (январь 2027) | Запуск |
|---|---|---|---|
| core-service | JUnit 5, Mockito, MockMvc, Testcontainers | 77 классов, ~540 тестов (`@Test` + `@ParameterizedTest`) | `cd core-service && mvn verify` |
| order-service | то же + `MockRestServiceServer`, STOMP-клиент | 64 класса, ~380 тестов | `cd order-service && mvn verify` |
| frontend | Vitest + Testing Library | 51 файл, ~190 тестов | `cd frontend && npm test` |
| e2e | Playwright (Chromium), бэкенд мокается `page.route` | 3 файла, 6 сценариев | `cd frontend && npm run e2e` |

`mvn verify` падает, если покрытие JaCoCo ниже **70 %** (отчёт — `target/site/jacoco/index.html`).
Testcontainers сам поднимает PostgreSQL 16 в Docker — нужен только запущенный Docker.

## Какие бывают тесты backend

| Вид | Примеры | Что проверяет |
|---|---|---|
| Модульные (Mockito) | `CategoryServiceTest`, `DishServiceTest`, `VenueServiceTest`, `QuoteServiceTest` | логика сервиса без БД |
| Срез веб-слоя `@WebMvcTest` | `OrderHistoryControllerTest` (с настоящей `SecurityConfig`) | контроллер, валидация, права |
| Срез JPA `@DataJpaTest` | `OrderSpecsTest`, `VenueHoursRepositoryTest` | запросы и `Specification` на настоящем PostgreSQL |
| API (MockMvc + Testcontainers) | `CreateOrderApiTest`, `KitchenApiTest`, `ReservationApiTest`, `VisitApiTest`, `CashShiftApiTest` | сценарий целиком: HTTP → БД → ответ ProblemDetail |
| Права | `RoleMatrixTest` (core и order), `SecurityRulesTest`, `OwnershipGuardTest`, `OrderSecurityTest` | матрица «роль — эндпоинт — код», чужая точка → 403 |
| Конкурентность | `OrderConcurrencyTest`, `BookingSchedulerParallelTest` | параллельные запросы, блокировки, `EXCLUDE` |
| Реальное время | `OrderWsTest`, `PaymentWsTest`, `StaffWsTest`, `UserQueueWsTest`, `StompAuthInterceptorTest` | события STOMP после коммита, доступ к топикам |
| Межсервисные | `CoreClientTest`, `OrderClientTest` (`MockRestServiceServer`) | тайм-ауты, повторы `@Retryable` только на 5xx |
| N+1 | `MenuQueryCountTest`, `StaffListQueryCountTest` | число SQL-запросов не растёт с объёмом данных |
| Планировщики | `BookingSchedulerTest`, `PreorderReleaseSchedulerTest`, `StopListSchedulerTest` | переходы по времени (время — бин `Clock`) |
| Файлы | `DishImageApiTest`, `DishImageSizeLimitTest`, `FileStorageTest`, `ThumbnailsTest` | тип по первым байтам, лимиты 5 и 10 МБ (400 / 413), миниатюры |
| Эксплуатация | `ActuatorTest`, `AppPropertiesTest`, `RequestLogFilterTest`, `OrderMetricsTest`, `*HealthIndicatorTest` | health/info, валидация конфигурации, `X-Request-Id`, метрики |
| Переводы | `ErrorTextsCoverageTest` | у каждого текста ошибки есть кыргызский перевод |
| Настройки | `SettingDefaultsTest` | миграции положили все ключи `SettingKey` |

В тестах планировщики выключены (`app.scheduling.enabled=false`) и запускаются явно с подменённым `Clock`.

## Frontend

Тест лежит рядом с компонентом (`XxxPage.test.tsx`). Проверяются рендер на обоих языках, ошибки ProblemDetail,
права (`RequireRole`), корзина (`stores/cart.test.ts`), правила брони (`features/booking/rules.test.ts`),
подписки STOMP (`ws/useStomp.test.ts`).

## E2E (Playwright)

| Файл | Сценарий |
|---|---|
| `e2e/smoke.e2e.ts` | главная → меню → блюдо с обязательным вариантом → корзина; переключение языка на KG |
| `e2e/guest.e2e.ts` | QR → главная → корзина → оформление → оплата → статус, 375 px без горизонтальной прокрутки |
| `e2e/menu-staff.e2e.ts` | гость: комбо «Пицца + напиток» с размером → строка комбо в корзине; менеджер: новое комбо из блюд своей точки; повар: кола на стоп |

```bash
npx playwright install chromium    # один раз
npm run e2e
```

Если Chromium не скачивается, а Google Chrome установлен: `PW_CHANNEL=chrome npm run e2e`.

## Ручная проверка на локальном стенде

1. `docker compose up --build` с `.env` из `.env.example` (свои секреты и пароль админа).
2. Войти админом, завести по сотруднику на роль (повар KESE, официант 1 этажа, кассир, админ этажа).
3. Официант: начать смену → открыть стол 1-01 → добавить заказ из KESE и напитков.
4. Повар: принять → готово; официант: «К подаче» → «Подано» → оплата стола → гости ушли → стол убран.
5. Гость (режим телефона в браузере): доставка на 1000+ сом → онлайн → учебный банк «Оплатить» → статус.
6. Кассир: доставка → курьер → «Доставлено»; клиент в кабинете оставляет отзыв.
7. Гость: бронь 10 гостей на завтра (депозит) → оплатить → кассир «Подтвердить».

Скриншоты этой документации сняты именно так: локальный стенд `main` с демо-меню, данные созданы через API,
съёмка — Playwright (телефон 390×844 @2x, планшет 1280×800, компьютер 1440×900, ТВ 1920×1080).
