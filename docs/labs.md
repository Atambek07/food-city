# Соответствие лабораторным работам курса Java (ЛР 3–10)

Сверка требований методичек с кодом Food City (январь 2027). ✅ — есть, ❌ — нет (осознанно).

| ЛР | Требование | Статус | Где в Food City |
|---|---|---|---|
| 3 | REST, DTO-записи, `@Valid`, ProblemDetail, `@RestControllerAdvice` | ✅ | оба сервиса, `common/error/GlobalExceptionHandler` |
| 3 | Swagger `@Tag` / `@Operation`, бин `Clock`, MockMvc-тесты | ✅ | springdoc, `common/config`, `*ApiTest` |
| 4 | PostgreSQL, Flyway, JPA, `@Transactional`, отчёты на SQL | ✅ | отчёты на `JdbcTemplate` / `JdbcClient` (`report/`) |
| 4 | N+1 → `@EntityGraph` / загрузка пачками | ✅ | `@EntityGraph` на списке заказов; сторожа `MenuQueryCountTest`, `StaffListQueryCountTest` |
| 5 | `Pageable` + `PageResponse<T>` | ✅ | общий `PageResponse<T>` в `common` обоих сервисов: поиск блюд, список заказов |
| 5 | `Specification` — динамические фильтры | ✅ | `GET /api/admin/orders` (`OrderSpecs`) |
| 5 | `@Version` — оптимистическая блокировка | ✅ | все сущности со статусом |
| 5 | Mockito, `@WebMvcTest`, `@DataJpaTest`, Testcontainers, JaCoCo с порогом | ✅ | порог 70 % в `pom.xml` обоих сервисов |
| 6 | JWT (Nimbus), роли, BCrypt, refresh, 401/403 в ProblemDetail, `@SecurityScheme` | ✅ | `auth/`, `common/security` |
| 6 | `@EnableMethodSecurity` + `@PreAuthorize` с проверкой владельца | ✅ | `@ownershipGuard.isOwnVenue(#filter.venueId())` |
| 6 | Параметризованная матрица «роль — эндпоинт — код» | ✅ | `RoleMatrixTest` в core и order |
| 7 | `RestClient` с тайм-аутами | ✅ | core ↔ order, банк |
| 7 | `@Cacheable` | ✅ | публичное меню, Caffeine, TTL 10 мин |
| 7 | `CompletableFuture` + виртуальные потоки, `orTimeout` | ✅ | `BookingScheduler`: ≤ 8 параллельно, 10 с |
| 7 | Гонки: блокировки `PESSIMISTIC_WRITE` + тест | ✅ | 10 репозиториев, `OrderConcurrencyTest` |
| 7 | Загрузка файлов: тип по байтам, лимиты 5 МБ (400) и 10 МБ (413), защита от обхода каталогов | ✅ | `file/FileStorage` |
| 7 | `@Scheduled` | ✅ | 8 задач ([business-logic.md](business-logic.md#9-фоновые-задачи-scheduled)) |
| 7 | `@EnableAsync`, свой пул, `@Async` | ✅ | уведомления, Telegram, Web Push |
| 7 | `@Async`-миниатюра (`ImageIO`), `?size=small` | ✅ | фото блюд 200 px |
| 7 | `@Retryable` + тесты `MockRestServiceServer` | ✅ | вызовы core из order, 3 попытки |
| 8 | Thymeleaf + HTMX, formLogin, CSRF | ❌ | интерфейс — React SPA, решение команды |
| 8 | WebSocket STOMP, `/topic`, `@TransactionalEventListener(AFTER_COMMIT)` | ✅ | кухня, официант, касса, зал, статусы |
| 8 | Личная очередь `/user/queue/...` (`convertAndSendToUser`) | ✅ | `/user/queue/notifications` для вошедшего клиента |
| 9 | Многоэтапный Dockerfile, непривилегированный пользователь | ✅ | слои `jarmode=tools`, uid 10001 |
| 9 | Compose: `pg_isready`, `service_healthy`, `.env.example`, том для файлов | ✅ | `compose.yaml` |
| 9 | Профили `dev` / `prod` | ✅ | prod — JSON-лог ECS, Swagger закрыт |
| 9 | `@ConfigurationProperties` + `@Validated` | ✅ | `AppProperties` |
| 9 | Actuator: health/info/metrics, liveness/readiness, `build-info` | ✅ | детали и metrics — только ADMIN |
| 9 | Свой `HealthIndicator` внешнего сервиса | ✅ | соседний сервис core ↔ order |
| 9 | Метрики `MeterRegistry` (Counter, Gauge, Timer) | ✅ | `foodcity.orders.*`, `foodcity.*.requests` |
| 9 | `X-Request-Id` → MDC, `requestId` в ProblemDetail, строка лога на запрос | ✅ | `RequestLogFilter` |
| 9 | Graceful shutdown | ✅ | 20 с |
| 9 доп. | Prometheus + Grafana, дашборд RPS / p95 / 5xx / бизнес-метрика | ✅ | `monitoring/`, `/grafana/` на проде |
| 10 | Журнал действий в той же транзакции | ✅ | `audit_log` |
| 10 | Деньги в `BigDecimal` / `numeric` | ✅ | везде |
| 10 | Покрытие ≥ 70 %, README | ✅ | JaCoCo, этот репозиторий |
