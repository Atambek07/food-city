# Схема баз данных

> Сгенерировано из `information_schema` и `pg_constraint` живых БД стенда `main` от 2027-01-01 (после всех миграций Flyway).
> Схему меняют только миграции `src/main/resources/db/migration/V<номер>__<описание>.sql`; применённые миграции не правят.

У каждого сервиса своя база: `core_db` и `order_db`. Ссылки между базами (`customer_id`, `venue_id`, `dish_id`, `reservation_id`)
хранятся числом без внешнего ключа; названия и цены в заказе — снимком (ADR 0005). Деньги — `numeric(10,2)`, время — `timestamptz`.

## core_db (core-service) — 17 таблиц

Миграции: V1 venue, V2 setting, V3 app user, V4 hall and table, V5 category and dish, V6 modifier group and option, V7 workday last reset, V8 venue hours, V9 banner, V50 zone and reservation, V51 reservation order sync, V52 combo, V53 table layout and demo, V54 audit log, V55 bar venue by floor, V56 floor admin role, V60 dish allergens, V65 layout and booking buffer, V66 category name kg case.

| Таблица | Назначение |
|---|---|
| [`app_user`](#core-app-user) | Пользователи: клиенты и сотрудники. Телефон — логин, пароль BCrypt, роль, точка (повар/менеджер), зал (официант/админ этажа). |
| [`audit_log`](#core-audit-log) | Журнал действий сотрудников (кто, что, над чем, когда) — пишется в той же транзакции. |
| [`banner`](#core-banner) | Баннеры акций на главной (KG/RU, период показа). |
| [`category`](#core-category) | Разделы меню точки (KG/RU), цех кухни (`station`), порядок. |
| [`combo`](#core-combo) | Комбо точки: фиксированная цена и окно времени (например, бизнес-ланч 11:00–16:00). |
| [`combo_slot`](#core-combo-slot) | Слот комбо («Салат», «Суп», «Горячее»): гость выбирает одно блюдо. |
| [`combo_slot_dish`](#core-combo-slot-dish) | Какие блюда можно выбрать в слоте комбо. |
| [`dining_table`](#core-dining-table) | Столы: номер, зал, места, QR-токен, зона, тип места, форма и координаты на плане, пометка DEMO. |
| [`dish`](#core-dish) | Блюда: KG/RU, цена, вес, время готовки, фото, аллергены, теги, расписание, стоп-лист. |
| [`hall`](#core-hall) | Залы (этажи) фуд-холла, доступность для брони. |
| [`modifier_group`](#core-modifier-group) | Группа выбора у блюда (SINGLE/MULTI, min/max, обязательная). |
| [`modifier_option`](#core-modifier-option) | Вариант группы с доплатой и своим стоп-листом. |
| [`reservation`](#core-reservation) | Брони стола или зоны: период, гости, статус, депозит, предзаказ. Пересечения запрещены `EXCLUDE USING gist`. |
| [`setting`](#core-setting) | Настройки core (ключ — значение): сроки брони, депозит, начало рабочего дня и т. д. |
| [`venue`](#core-venue) | Точки фуд-холла (KESE Чайкана, Tez Tez Pizza, Напитки): slug, рейтинг, временное закрытие. |
| [`venue_hours`](#core-venue-hours) | Часы работы точки по дням недели. |
| [`zone`](#core-zone) | Зоны зала для брони целиком (банкет, VIP). |

<a id="core-app-user"></a>

### core_db.app_user

Пользователи: клиенты и сотрудники. Телефон — логин, пароль BCrypt, роль, точка (повар/менеджер), зал (официант/админ этажа).

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `phone` | character varying | нет |  |
| `email` | character varying | да |  |
| `name` | character varying | нет |  |
| `password_hash` | character varying | нет |  |
| `role` | character varying | нет |  |
| `venue_id` | bigint | да |  |
| `hall_id` | bigint | да |  |
| `active` | boolean | нет | `true` |
| `lang` | character varying | нет | `'ru'::character varying` |
| `created_at` | timestamp with time zone | нет | `now()` |

Ограничения:

- `app_user_email_uk`: `UNIQUE (email)`
- `app_user_hall_ck`: `CHECK ((((role)::text <> ALL ((ARRAY['WAITER'::character varying, 'FLOOR_ADMIN'::character varying])::text[])) OR (hall_id IS NOT NULL)))`
- `app_user_hall_fk`: `FOREIGN KEY (hall_id) REFERENCES hall(id)`
- `app_user_lang_ck`: `CHECK (((lang)::text = ANY ((ARRAY['kg'::character varying, 'ru'::character varying])::text[])))`
- `app_user_phone_uk`: `UNIQUE (phone)`
- `app_user_role_ck`: `CHECK (((role)::text = ANY ((ARRAY['CUSTOMER'::character varying, 'COOK'::character varying, 'VENUE_MANAGER'::character varying, 'WAITER'::character varying, 'CASHIER'::character varying, 'ADMIN'::character varying, 'FLOOR_ADMIN'::character varying])::text[])))`
- `app_user_venue_ck`: `CHECK ((((role)::text <> ALL ((ARRAY['COOK'::character varying, 'VENUE_MANAGER'::character varying])::text[])) OR (venue_id IS NOT NULL)))`
- `app_user_venue_id_fkey`: `FOREIGN KEY (venue_id) REFERENCES venue(id)`

<a id="core-audit-log"></a>

### core_db.audit_log

Журнал действий сотрудников (кто, что, над чем, когда) — пишется в той же транзакции.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `actor_id` | character varying | да |  |
| `action` | character varying | нет |  |
| `entity` | character varying | нет |  |
| `entity_id` | character varying | да |  |
| `details` | jsonb | да |  |
| `created_at` | timestamp with time zone | нет | `now()` |

<a id="core-banner"></a>

### core_db.banner

Баннеры акций на главной (KG/RU, период показа).

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `title_kg` | character varying | нет |  |
| `title_ru` | character varying | нет |  |
| `image_url` | character varying | нет |  |
| `link` | character varying | да |  |
| `starts_at` | timestamp with time zone | да |  |
| `ends_at` | timestamp with time zone | да |  |
| `sort_order` | integer | нет | `0` |

Ограничения:

- `banner_period_ck`: `CHECK ((ends_at > starts_at))`

<a id="core-category"></a>

### core_db.category

Разделы меню точки (KG/RU), цех кухни (`station`), порядок.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `venue_id` | bigint | нет |  |
| `name_kg` | character varying | нет |  |
| `name_ru` | character varying | нет |  |
| `station` | character varying | да |  |
| `sort_order` | integer | нет | `0` |

Ограничения:

- `category_station_ck`: `CHECK (((station)::text = ANY ((ARRAY['HOT'::character varying, 'COLD'::character varying, 'GRILL'::character varying, 'BAKERY'::character varying, 'PIZZA'::character varying, 'KITCHEN'::character varying])::text[])))`
- `category_venue_fk`: `FOREIGN KEY (venue_id) REFERENCES venue(id)`

<a id="core-combo"></a>

### core_db.combo

Комбо точки: фиксированная цена и окно времени (например, бизнес-ланч 11:00–16:00).

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `venue_id` | bigint | нет |  |
| `name_kg` | character varying | нет |  |
| `name_ru` | character varying | нет |  |
| `price` | numeric | нет |  |
| `active_from` | time without time zone | да |  |
| `active_to` | time without time zone | да |  |
| `image_url` | character varying | да |  |

Ограничения:

- `combo_price_ck`: `CHECK ((price > (0)::numeric))`
- `combo_venue_id_fkey`: `FOREIGN KEY (venue_id) REFERENCES venue(id)`
- `combo_window_ck`: `CHECK (((active_from IS NULL) OR (active_to IS NULL) OR (active_from <> active_to)))`

<a id="core-combo-slot"></a>

### core_db.combo_slot

Слот комбо («Салат», «Суп», «Горячее»): гость выбирает одно блюдо.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `combo_id` | bigint | нет |  |
| `name_kg` | character varying | нет |  |
| `name_ru` | character varying | нет |  |
| `sort_order` | integer | нет | `0` |

Ограничения:

- `combo_slot_combo_id_fkey`: `FOREIGN KEY (combo_id) REFERENCES combo(id) ON DELETE CASCADE`

<a id="core-combo-slot-dish"></a>

### core_db.combo_slot_dish

Какие блюда можно выбрать в слоте комбо.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `slot_id` | bigint | нет |  |
| `dish_id` | bigint | нет |  |

Ограничения:

- `combo_slot_dish_dish_id_fkey`: `FOREIGN KEY (dish_id) REFERENCES dish(id) ON DELETE CASCADE`
- `combo_slot_dish_slot_id_fkey`: `FOREIGN KEY (slot_id) REFERENCES combo_slot(id) ON DELETE CASCADE`
- `combo_slot_dish_uq`: `UNIQUE (slot_id, dish_id)`

<a id="core-dining-table"></a>

### core_db.dining_table

Столы: номер, зал, места, QR-токен, зона, тип места, форма и координаты на плане, пометка DEMO.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `hall_id` | bigint | нет |  |
| `number` | character varying | нет |  |
| `capacity` | integer | нет |  |
| `qr_token` | character varying | нет |  |
| `bookable` | boolean | нет | `false` |
| `active` | boolean | нет | `true` |
| `zone_id` | bigint | да |  |
| `seat_type` | character varying | да |  |
| `shape` | character varying | да |  |
| `pos_x` | numeric | да |  |
| `pos_y` | numeric | да |  |
| `rotation` | integer | нет | `0` |
| `width` | numeric | да |  |
| `height` | numeric | да |  |
| `is_demo` | boolean | нет | `false` |
| `version` | bigint | нет | `0` |

Ограничения:

- `dining_table_capacity_ck`: `CHECK ((capacity > 0))`
- `dining_table_hall_fk`: `FOREIGN KEY (hall_id) REFERENCES hall(id)`
- `dining_table_hall_number_uk`: `UNIQUE (hall_id, number)`
- `dining_table_height_ck`: `CHECK (((height > (0)::numeric) AND (height <= (1000)::numeric)))`
- `dining_table_pos_x_ck`: `CHECK (((pos_x >= (0)::numeric) AND (pos_x <= (1000)::numeric)))`
- `dining_table_pos_y_ck`: `CHECK (((pos_y >= (0)::numeric) AND (pos_y <= (1000)::numeric)))`
- `dining_table_qr_token_uk`: `UNIQUE (qr_token)`
- `dining_table_rotation_ck`: `CHECK (((rotation >= 0) AND (rotation <= 359)))`
- `dining_table_seat_type_ck`: `CHECK (((seat_type)::text = ANY ((ARRAY['SOFA_4'::character varying, 'CHAIRS_4'::character varying, 'CHAIRS_2'::character varying, 'ROUND_SOFA_4'::character varying, 'WALL_SOFA_2'::character varying])::text[])))`
- `dining_table_shape_ck`: `CHECK (((shape)::text = ANY ((ARRAY['RECT'::character varying, 'ROUND'::character varying])::text[])))`
- `dining_table_width_ck`: `CHECK (((width > (0)::numeric) AND (width <= (1000)::numeric)))`
- `dining_table_zone_id_fkey`: `FOREIGN KEY (zone_id) REFERENCES zone(id)`

<a id="core-dish"></a>

### core_db.dish

Блюда: KG/RU, цена, вес, время готовки, фото, аллергены, теги, расписание, стоп-лист.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `venue_id` | bigint | нет |  |
| `category_id` | bigint | нет |  |
| `name_kg` | character varying | нет |  |
| `name_ru` | character varying | нет |  |
| `description_kg` | text | да |  |
| `description_ru` | text | да |  |
| `image_url` | character varying | да |  |
| `price` | numeric | нет |  |
| `weight` | character varying | да |  |
| `prep_minutes` | integer | нет |  |
| `tags` | ARRAY | нет | `'{}'::text[]` |
| `available` | boolean | нет | `true` |
| `available_from` | time without time zone | да |  |
| `available_to` | time without time zone | да |  |
| `version` | bigint | нет | `0` |
| `allergens` | ARRAY | нет | `'{}'::text[]` |
| `ingredients_kg` | character varying | да |  |
| `ingredients_ru` | character varying | да |  |
| `is_new` | boolean | нет | `false` |
| `is_recommended` | boolean | нет | `false` |

Ограничения:

- `dish_category_fk`: `FOREIGN KEY (category_id) REFERENCES category(id)`
- `dish_prep_minutes_ck`: `CHECK ((prep_minutes > 0))`
- `dish_price_ck`: `CHECK ((price >= (0)::numeric))`
- `dish_venue_fk`: `FOREIGN KEY (venue_id) REFERENCES venue(id)`

<a id="core-hall"></a>

### core_db.hall

Залы (этажи) фуд-холла, доступность для брони.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `name_kg` | character varying | нет |  |
| `name_ru` | character varying | нет |  |
| `floor` | smallint | нет |  |
| `bookable` | boolean | нет | `false` |

<a id="core-modifier-group"></a>

### core_db.modifier_group

Группа выбора у блюда (SINGLE/MULTI, min/max, обязательная).

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `dish_id` | bigint | нет |  |
| `name_kg` | character varying | нет |  |
| `name_ru` | character varying | нет |  |
| `type` | character varying | нет |  |
| `min_select` | integer | нет |  |
| `max_select` | integer | нет |  |
| `required` | boolean | нет |  |
| `sort_order` | integer | нет | `0` |

Ограничения:

- `modifier_group_dish_fk`: `FOREIGN KEY (dish_id) REFERENCES dish(id) ON DELETE CASCADE`
- `modifier_group_max_ck`: `CHECK ((max_select >= 1))`
- `modifier_group_min_ck`: `CHECK ((min_select >= 0))`
- `modifier_group_min_max_ck`: `CHECK ((min_select <= max_select))`
- `modifier_group_required_ck`: `CHECK (((NOT required) OR (min_select >= 1)))`
- `modifier_group_single_ck`: `CHECK ((((type)::text <> 'SINGLE'::text) OR (max_select = 1)))`
- `modifier_group_type_ck`: `CHECK (((type)::text = ANY ((ARRAY['SINGLE'::character varying, 'MULTI'::character varying])::text[])))`

<a id="core-modifier-option"></a>

### core_db.modifier_option

Вариант группы с доплатой и своим стоп-листом.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `group_id` | bigint | нет |  |
| `name_kg` | character varying | нет |  |
| `name_ru` | character varying | нет |  |
| `price_delta` | numeric | нет | `0` |
| `available` | boolean | нет | `true` |
| `sort_order` | integer | нет | `0` |

Ограничения:

- `modifier_option_group_fk`: `FOREIGN KEY (group_id) REFERENCES modifier_group(id) ON DELETE CASCADE`
- `modifier_option_price_delta_ck`: `CHECK ((price_delta >= (0)::numeric))`

<a id="core-reservation"></a>

### core_db.reservation

Брони стола или зоны: период, гости, статус, депозит, предзаказ. Пересечения запрещены `EXCLUDE USING gist`.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `public_token` | character varying | нет |  |
| `hall_id` | bigint | нет |  |
| `table_id` | bigint | да |  |
| `zone_id` | bigint | да |  |
| `starts_at` | timestamp with time zone | нет |  |
| `ends_at` | timestamp with time zone | нет |  |
| `guests` | integer | нет |  |
| `occasion` | character varying | да |  |
| `customer_id` | bigint | да |  |
| `name` | character varying | нет |  |
| `phone` | character varying | нет |  |
| `comment` | character varying | да |  |
| `lang` | character varying | нет | `'ru'::character varying` |
| `status` | character varying | нет |  |
| `cancel_reason` | character varying | да |  |
| `deposit_amount` | numeric | да |  |
| `deposit_payment_id` | bigint | да |  |
| `deposit_paid_at` | timestamp with time zone | да |  |
| `deposit_refunded_at` | timestamp with time zone | да |  |
| `preorder_order_id` | bigint | да |  |
| `preorder_order_token` | character varying | да |  |
| `consent_at` | timestamp with time zone | нет |  |
| `reminded_at` | timestamp with time zone | да |  |
| `created_at` | timestamp with time zone | нет | `now()` |
| `version` | bigint | нет | `0` |
| `pending_since` | timestamp with time zone | да |  |
| `deposit_action` | character varying | да |  |
| `deposit_action_attempts` | integer | нет | `0` |
| `deposit_action_failed_at` | timestamp with time zone | да |  |
| `preorder_cancel_pending` | boolean | нет | `false` |
| `preorder_cancel_attempts` | integer | нет | `0` |
| `preorder_cancel_failed_at` | timestamp with time zone | да |  |
| `buffer_minutes` | integer | нет | `0` |
| `period` | tstzrange | нет |  |

Ограничения:

- `reservation_buffer_minutes_check`: `CHECK ((buffer_minutes >= 0))`
- `reservation_customer_id_fkey`: `FOREIGN KEY (customer_id) REFERENCES app_user(id)`
- `reservation_deposit_action_ck`: `CHECK (((deposit_action)::text = ANY ((ARRAY['REFUND'::character varying, 'VOID'::character varying])::text[])))`
- `reservation_deposit_ck`: `CHECK (((deposit_amount IS NULL) OR (deposit_amount > (0)::numeric)))`
- `reservation_guests_ck`: `CHECK ((guests > 0))`
- `reservation_hall_id_fkey`: `FOREIGN KEY (hall_id) REFERENCES hall(id)`
- `reservation_lang_ck`: `CHECK (((lang)::text = ANY ((ARRAY['kg'::character varying, 'ru'::character varying])::text[])))`
- `reservation_period_ck`: `CHECK ((ends_at > starts_at))`
- `reservation_public_token_uk`: `UNIQUE (public_token)`
- `reservation_status_ck`: `CHECK (((status)::text = ANY ((ARRAY['AWAITING_DEPOSIT'::character varying, 'PENDING'::character varying, 'CONFIRMED'::character varying, 'SEATED'::character varying, 'COMPLETED'::character varying, 'CANCELLED'::character varying, 'NO_SHOW'::character varying])::text[])))`
- `reservation_table_id_fkey`: `FOREIGN KEY (table_id) REFERENCES dining_table(id)`
- `reservation_table_no_overlap`: `EXCLUDE USING gist (table_id WITH =, period WITH &&) WHERE (((status)::text = ANY ((ARRAY['AWAITING_DEPOSIT'::character varying, 'PENDING'::character varying, 'CONFIRMED'::character varying, 'SEATED'::character varying])::text[])))`
- `reservation_target_ck`: `CHECK ((num_nonnulls(table_id, zone_id) = 1))`
- `reservation_zone_id_fkey`: `FOREIGN KEY (zone_id) REFERENCES zone(id)`
- `reservation_zone_no_overlap`: `EXCLUDE USING gist (zone_id WITH =, period WITH &&) WHERE (((status)::text = ANY ((ARRAY['AWAITING_DEPOSIT'::character varying, 'PENDING'::character varying, 'CONFIRMED'::character varying, 'SEATED'::character varying])::text[])))`

<a id="core-setting"></a>

### core_db.setting

Настройки core (ключ — значение): сроки брони, депозит, начало рабочего дня и т. д.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `key` | character varying | нет |  |
| `value` | text | нет |  |

<a id="core-venue"></a>

### core_db.venue

Точки фуд-холла (KESE Чайкана, Tez Tez Pizza, Напитки): slug, рейтинг, временное закрытие.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `slug` | character varying | нет |  |
| `name_kg` | character varying | нет |  |
| `name_ru` | character varying | нет |  |
| `description_kg` | text | да |  |
| `description_ru` | text | да |  |
| `logo_url` | character varying | да |  |
| `cover_url` | character varying | да |  |
| `is_paused` | boolean | нет | `false` |
| `sort_order` | integer | нет | `0` |
| `rating_avg` | numeric | нет | `0` |
| `rating_count` | integer | нет | `0` |

Ограничения:

- `venue_slug_uk`: `UNIQUE (slug)`

<a id="core-venue-hours"></a>

### core_db.venue_hours

Часы работы точки по дням недели.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `venue_id` | bigint | нет |  |
| `day_of_week` | smallint | нет |  |
| `open_time` | time without time zone | нет |  |
| `close_time` | time without time zone | нет |  |

Ограничения:

- `venue_hours_day_ck`: `CHECK (((day_of_week >= 1) AND (day_of_week <= 7)))`
- `venue_hours_time_ck`: `CHECK (((open_time < close_time) OR (close_time = '24:00:00'::time without time zone)))`
- `venue_hours_venue_day_uq`: `UNIQUE (venue_id, day_of_week)`
- `venue_hours_venue_fk`: `FOREIGN KEY (venue_id) REFERENCES venue(id) ON DELETE CASCADE`

<a id="core-zone"></a>

### core_db.zone

Зоны зала для брони целиком (банкет, VIP).

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `hall_id` | bigint | нет |  |
| `name_kg` | character varying | нет |  |
| `name_ru` | character varying | нет |  |
| `capacity` | integer | нет |  |

Ограничения:

- `zone_capacity_ck`: `CHECK ((capacity > 0))`
- `zone_hall_id_fkey`: `FOREIGN KEY (hall_id) REFERENCES hall(id)`

## order_db (order-service) — 29 таблиц

Миграции: V1 setting, V2 orders, V4 payments, V5 on site payment, V6 tg subscription, V7 deposit notified, V8 deposit access token, V9 promo, V10 push subscription, V11 review, V12 loyalty, V13 order phone optional, V14 order item combo, V15 courier, V16 delivery courier and saved address, V17 guest qr ordering and free delivery, V18 audit log, V19 shift and visit, V20 venue order delay, V21 free delivery from 1000, V22 venue order course, V23 partial payments, V24 cash shift, V25 cash shift payments, V26 venue order rush, V27 staff request, V28 floor tasks alerts, V29 guest calls, V40 external orders, V41 staff chat cover, V45 table assignment, V46 delivery min total 1000.

| Таблица | Назначение |
|---|---|
| [`audit_log`](#order-audit-log) | Журнал действий сотрудников order-service. |
| [`bank_payment`](#order-bank-payment) | Платежи учебного банка (имитация внешнего банка): сумма, статус, callback. |
| [`cash_movement`](#order-cash-movement) | Внесения и изъятия наличных в кассовой смене. |
| [`cash_shift`](#order-cash-shift) | Кассовая смена: открытие с остатком, закрытие с пересчётом. |
| [`courier`](#order-courier) | Курьеры (без входа в систему). |
| [`delivery`](#order-delivery) | Адрес доставки заказа, курьер, время отправки и доставки. |
| [`loyalty_account`](#order-loyalty-account) | Баллы клиента (функция выключена решением владельца 29.12, таблица осталась). |
| [`loyalty_tx`](#order-loyalty-tx) | Движения баллов (выключено, см. выше). |
| [`notify_dedup`](#order-notify-dedup) | Защита от повторной отправки одного уведомления. |
| [`order_counter`](#order-order-counter) | Счётчик номеров заказов `F-0001` на рабочий день. |
| [`order_item`](#order-order-item) | Позиции подзаказа: снимок названия и цены, количество, курс, комбо, статус готовности. |
| [`order_item_mod`](#order-order-item-mod) | Выбранные варианты позиции (снимок названия и доплаты). |
| [`orders`](#order-orders) | Заказ гостя: тип, канал, стол/визит, телефон, суммы, статус оплаты, публичный токен. |
| [`payment`](#order-payment) | Платёж по заказу или визиту: способ, провайдер, сумма, сдача, кассовая смена. |
| [`promo`](#order-promo) | Промокоды (выключены решением владельца 29.12, таблица осталась). |
| [`promo_usage`](#order-promo-usage) | Использования промокодов (выключено). |
| [`push_subscription`](#order-push-subscription) | Подписки браузера на Web Push. |
| [`review`](#order-review) | Отзывы на подзаказ (звёзды, текст), ответ менеджера, скрытие админом. |
| [`saved_address`](#order-saved-address) | Сохранённые адреса доставки клиента. |
| [`setting`](#order-setting) | Настройки order (ключ — значение): доставка, тайм-ауты оплаты, пороги предупреждений «Зала». |
| [`shift_break`](#order-shift-break) | Перерывы в смене сотрудника. |
| [`staff_message`](#order-staff-message) | Сообщения чата сотрудников. |
| [`staff_request`](#order-staff-request) | Запросы и поручения: вызов гостя, счёт, пожелание, помощь, передача стола, задача от админа. |
| [`staff_shift`](#order-staff-shift) | Смены сотрудников (на смене / перерыв / закрыта). |
| [`status_history`](#order-status-history) | История смены статусов заказа и подзаказов. |
| [`table_assignment`](#order-table-assignment) | Назначение столов официанту на смену. |
| [`table_visit`](#order-table-visit) | Визит (обслуживание стола): открыт → обслуживается → счёт → оплачен → уборка → закрыт. |
| [`tg_subscription`](#order-tg-subscription) | Подписки на уведомления в Telegram по заказу или брони. |
| [`venue_order`](#order-venue-order) | Подзаказ одной точки: статус кухни, время готовности, задержка, срочность, курс. |

<a id="order-audit-log"></a>

### order_db.audit_log

Журнал действий сотрудников order-service.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `actor_id` | character varying | да |  |
| `action` | character varying | нет |  |
| `entity` | character varying | нет |  |
| `entity_id` | character varying | да |  |
| `details` | jsonb | да |  |
| `created_at` | timestamp with time zone | нет | `now()` |

<a id="order-bank-payment"></a>

### order_db.bank_payment

Платежи учебного банка (имитация внешнего банка): сумма, статус, callback.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | character varying | нет |  |
| `merchant_ref` | character varying | нет |  |
| `amount` | numeric | нет |  |
| `refunded_amount` | numeric | нет | `0` |
| `status` | character varying | нет |  |
| `callback_url` | character varying | нет |  |
| `callback_sent_at` | timestamp with time zone | да |  |
| `callback_attempts` | integer | нет | `0` |
| `created_at` | timestamp with time zone | нет | `now()` |
| `version` | bigint | нет | `0` |

Ограничения:

- `bank_payment_amount_check`: `CHECK ((amount > (0)::numeric))`
- `bank_payment_check`: `CHECK (((refunded_amount >= (0)::numeric) AND (refunded_amount <= amount)))`
- `bank_payment_status_check`: `CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'PAID'::character varying, 'FAILED'::character varying, 'REFUNDED'::character varying])::text[])))`

<a id="order-cash-movement"></a>

### order_db.cash_movement

Внесения и изъятия наличных в кассовой смене.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `shift_id` | bigint | нет |  |
| `type` | character varying | нет |  |
| `amount` | numeric | нет |  |
| `reason` | character varying | нет |  |
| `created_at` | timestamp with time zone | нет |  |

Ограничения:

- `cash_movement_amount_check`: `CHECK ((amount > (0)::numeric))`
- `cash_movement_reason_check`: `CHECK ((length(btrim((reason)::text)) > 0))`
- `cash_movement_shift_id_fkey`: `FOREIGN KEY (shift_id) REFERENCES cash_shift(id)`
- `cash_movement_type_check`: `CHECK (((type)::text = ANY ((ARRAY['IN'::character varying, 'OUT'::character varying])::text[])))`

<a id="order-cash-shift"></a>

### order_db.cash_shift

Кассовая смена: открытие с остатком, закрытие с пересчётом.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `cashier_id` | bigint | нет |  |
| `opened_at` | timestamp with time zone | нет |  |
| `opening_float` | numeric | нет |  |
| `closed_at` | timestamp with time zone | да |  |
| `expected` | numeric | да |  |
| `counted` | numeric | да |  |
| `version` | bigint | нет | `0` |
| `cashier_name` | character varying | да |  |

Ограничения:

- `cash_shift_check`: `CHECK ((((closed_at IS NULL) = (counted IS NULL)) AND ((closed_at IS NULL) = (expected IS NULL))))`
- `cash_shift_counted_check`: `CHECK ((counted >= (0)::numeric))`
- `cash_shift_opening_float_check`: `CHECK ((opening_float >= (0)::numeric))`

<a id="order-courier"></a>

### order_db.courier

Курьеры (без входа в систему).

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `name` | character varying | нет |  |
| `phone` | character varying | нет |  |
| `active` | boolean | нет | `true` |

Ограничения:

- `courier_phone_ck`: `CHECK (((phone)::text ~ '^\+996[0-9]{9}$'::text))`

<a id="order-delivery"></a>

### order_db.delivery

Адрес доставки заказа, курьер, время отправки и доставки.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `order_id` | bigint | нет |  |
| `address` | character varying | нет |  |
| `landmark` | character varying | да |  |
| `entrance` | character varying | да |  |
| `floor` | character varying | да |  |
| `apartment` | character varying | да |  |
| `comment` | character varying | да |  |
| `courier_id` | bigint | да |  |
| `sent_at` | timestamp with time zone | да |  |
| `delivered_at` | timestamp with time zone | да |  |
| `courier_name` | character varying | да |  |
| `courier_phone` | character varying | да |  |

Ограничения:

- `delivery_courier_fk`: `FOREIGN KEY (courier_id) REFERENCES courier(id)`
- `delivery_order_id_fkey`: `FOREIGN KEY (order_id) REFERENCES orders(id)`

<a id="order-loyalty-account"></a>

### order_db.loyalty_account

Баллы клиента (функция выключена решением владельца 29.12, таблица осталась).

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `customer_id` | bigint | нет |  |
| `balance` | numeric | нет | `0` |
| `updated_at` | timestamp with time zone | нет | `now()` |

Ограничения:

- `loyalty_account_balance_check`: `CHECK ((balance >= (0)::numeric))`

<a id="order-loyalty-tx"></a>

### order_db.loyalty_tx

Движения баллов (выключено, см. выше).

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет | `nextval('loyalty_tx_id_seq'::regclass)` |
| `customer_id` | bigint | нет |  |
| `order_id` | bigint | нет |  |
| `amount` | numeric | нет |  |
| `type` | character varying | нет |  |
| `created_at` | timestamp with time zone | нет | `now()` |

Ограничения:

- `loyalty_tx_amount_check`: `CHECK ((amount <> (0)::numeric))`
- `loyalty_tx_customer_id_fkey`: `FOREIGN KEY (customer_id) REFERENCES loyalty_account(customer_id)`
- `loyalty_tx_once`: `UNIQUE (order_id, type)`
- `loyalty_tx_order_id_fkey`: `FOREIGN KEY (order_id) REFERENCES orders(id)`
- `loyalty_tx_type_check`: `CHECK (((type)::text = ANY ((ARRAY['EARN'::character varying, 'SPEND'::character varying, 'REFUND'::character varying])::text[])))`

<a id="order-notify-dedup"></a>

### order_db.notify_dedup

Защита от повторной отправки одного уведомления.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `dedup_key` | character varying | нет |  |
| `created_at` | timestamp with time zone | нет | `now()` |

<a id="order-order-counter"></a>

### order_db.order_counter

Счётчик номеров заказов `F-0001` на рабочий день.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `business_date` | date | нет |  |
| `last_number` | integer | нет | `0` |

<a id="order-order-item"></a>

### order_db.order_item

Позиции подзаказа: снимок названия и цены, количество, курс, комбо, статус готовности.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `venue_order_id` | bigint | нет |  |
| `dish_id` | bigint | нет |  |
| `name_kg` | character varying | нет |  |
| `name_ru` | character varying | нет |  |
| `station` | character varying | нет |  |
| `unit_price` | numeric | нет |  |
| `qty` | integer | нет |  |
| `comment` | character varying | да |  |
| `line_total` | numeric | нет |  |
| `ready_at` | timestamp with time zone | да |  |
| `combo_name_kg` | character varying | да |  |
| `combo_name_ru` | character varying | да |  |

Ограничения:

- `order_item_check`: `CHECK ((line_total = (unit_price * (qty)::numeric)))`
- `order_item_qty_check`: `CHECK ((qty > 0))`
- `order_item_station_check`: `CHECK (((station)::text = ANY ((ARRAY['HOT'::character varying, 'COLD'::character varying, 'GRILL'::character varying, 'BAKERY'::character varying, 'PIZZA'::character varying, 'KITCHEN'::character varying, 'BAR_1'::character varying, 'BAR_2'::character varying, 'BAR_3'::character varying])::text[])))`
- `order_item_unit_price_check`: `CHECK ((unit_price >= (0)::numeric))`
- `order_item_venue_order_id_fkey`: `FOREIGN KEY (venue_order_id) REFERENCES venue_order(id)`

<a id="order-order-item-mod"></a>

### order_db.order_item_mod

Выбранные варианты позиции (снимок названия и доплаты).

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `order_item_id` | bigint | нет |  |
| `group_name_kg` | character varying | нет |  |
| `group_name_ru` | character varying | нет |  |
| `option_name_kg` | character varying | нет |  |
| `option_name_ru` | character varying | нет |  |
| `price_delta` | numeric | нет |  |

Ограничения:

- `order_item_mod_order_item_id_fkey`: `FOREIGN KEY (order_item_id) REFERENCES order_item(id)`

<a id="order-orders"></a>

### order_db.orders

Заказ гостя: тип, канал, стол/визит, телефон, суммы, статус оплаты, публичный токен.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `number` | integer | нет |  |
| `business_date` | date | нет |  |
| `public_token` | character varying | нет |  |
| `customer_id` | bigint | да |  |
| `customer_name` | character varying | нет |  |
| `phone` | character varying | да |  |
| `type` | character varying | нет |  |
| `table_number` | character varying | да |  |
| `hall_id` | bigint | да |  |
| `serve_to_table` | boolean | нет | `true` |
| `scheduled_at` | timestamp with time zone | да |  |
| `reservation_id` | bigint | да |  |
| `status` | character varying | нет |  |
| `payment_method` | character varying | нет |  |
| `payment_status` | character varying | нет |  |
| `subtotal` | numeric | нет |  |
| `discount` | numeric | нет | `0` |
| `points_used` | numeric | нет | `0` |
| `deposit_applied` | numeric | нет | `0` |
| `delivery_fee` | numeric | нет | `0` |
| `total` | numeric | нет |  |
| `promo_code` | character varying | да |  |
| `comment` | character varying | да |  |
| `cancel_reason` | character varying | да |  |
| `lang` | character varying | нет |  |
| `idempotency_key` | character varying | да |  |
| `request_hash` | character varying | да |  |
| `consent_at` | timestamp with time zone | да |  |
| `created_at` | timestamp with time zone | нет | `now()` |
| `version` | bigint | нет | `0` |
| `visit_id` | bigint | да |  |
| `source` | character varying | нет | `'WEB'::character varying` |
| `external_ref` | character varying | да |  |

Ограничения:

- `orders_business_date_number_key`: `UNIQUE (business_date, number)`
- `orders_check`: `CHECK ((((type)::text <> 'DINE_IN'::text) OR (table_number IS NOT NULL)))`
- `orders_check1`: `CHECK ((((type)::text <> 'PREORDER'::text) OR (scheduled_at IS NOT NULL)))`
- `orders_check2`: `CHECK ((total = ((((subtotal - discount) - points_used) - deposit_applied) + delivery_fee)))`
- `orders_consent_check`: `CHECK (((consent_at IS NOT NULL) OR ((source)::text = ANY ((ARRAY['GLOVO'::character varying, 'YANDEX'::character varying])::text[]))))`
- `orders_delivery_fee_check`: `CHECK ((delivery_fee >= (0)::numeric))`
- `orders_deposit_applied_check`: `CHECK ((deposit_applied >= (0)::numeric))`
- `orders_discount_check`: `CHECK ((discount >= (0)::numeric))`
- `orders_idempotency_key_key`: `UNIQUE (idempotency_key)`
- `orders_lang_check`: `CHECK (((lang)::text = ANY ((ARRAY['kg'::character varying, 'ru'::character varying])::text[])))`
- `orders_payment_method_check`: `CHECK (((payment_method)::text = ANY ((ARRAY['CASH'::character varying, 'ONLINE'::character varying, 'AGGREGATOR'::character varying])::text[])))`
- `orders_payment_status_check`: `CHECK (((payment_status)::text = ANY ((ARRAY['UNPAID'::character varying, 'PENDING'::character varying, 'PAID'::character varying, 'REFUNDED'::character varying])::text[])))`
- `orders_points_used_check`: `CHECK ((points_used >= (0)::numeric))`
- `orders_public_token_key`: `UNIQUE (public_token)`
- `orders_source_check`: `CHECK (((source)::text = ANY ((ARRAY['WEB'::character varying, 'QR'::character varying, 'STAFF'::character varying, 'GLOVO'::character varying, 'YANDEX'::character varying])::text[])))`
- `orders_status_check`: `CHECK (((status)::text = ANY ((ARRAY['AWAITING_PAYMENT'::character varying, 'ACTIVE'::character varying, 'READY_FOR_DELIVERY'::character varying, 'OUT_FOR_DELIVERY'::character varying, 'COMPLETED'::character varying, 'CANCELLED'::character varying])::text[])))`
- `orders_subtotal_check`: `CHECK ((subtotal >= (0)::numeric))`
- `orders_total_check`: `CHECK ((total >= (0)::numeric))`
- `orders_type_check`: `CHECK (((type)::text = ANY ((ARRAY['DINE_IN'::character varying, 'PICKUP'::character varying, 'PREORDER'::character varying, 'DELIVERY'::character varying])::text[])))`
- `orders_visit_id_fkey`: `FOREIGN KEY (visit_id) REFERENCES table_visit(id)`

<a id="order-payment"></a>

### order_db.payment

Платёж по заказу или визиту: способ, провайдер, сумма, сдача, кассовая смена.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `order_id` | bigint | да |  |
| `reservation_id` | bigint | да |  |
| `provider` | character varying | нет |  |
| `amount` | numeric | нет |  |
| `refunded_amount` | numeric | нет | `0` |
| `status` | character varying | нет |  |
| `provider_ref` | character varying | да |  |
| `created_at` | timestamp with time zone | нет | `now()` |
| `paid_at` | timestamp with time zone | да |  |
| `version` | bigint | нет | `0` |
| `method` | character varying | нет |  |
| `paid_by` | character varying | да |  |
| `deposit_notified_at` | timestamp with time zone | да |  |
| `deposit_notify_attempts` | integer | нет | `0` |
| `deposit_next_retry_at` | timestamp with time zone | да |  |
| `deposit_notify_failed_at` | timestamp with time zone | да |  |
| `access_token` | character varying | да |  |
| `idempotency_key` | character varying | да |  |
| `cash_shift_id` | bigint | да |  |

Ограничения:

- `payment_access_token_only_deposit`: `CHECK (((access_token IS NULL) OR (reservation_id IS NOT NULL)))`
- `payment_amount_check`: `CHECK ((amount > (0)::numeric))`
- `payment_cash_shift_id_fkey`: `FOREIGN KEY (cash_shift_id) REFERENCES cash_shift(id)`
- `payment_check`: `CHECK (((refunded_amount >= (0)::numeric) AND (refunded_amount <= amount)))`
- `payment_check1`: `CHECK ((num_nonnulls(order_id, reservation_id) = 1))`
- `payment_method_check`: `CHECK (((method)::text = ANY ((ARRAY['CASH'::character varying, 'CARD'::character varying, 'QR'::character varying, 'ONLINE'::character varying, 'AGGREGATOR'::character varying])::text[])))`
- `payment_order_id_fkey`: `FOREIGN KEY (order_id) REFERENCES orders(id)`
- `payment_provider_check`: `CHECK (((provider)::text = ANY ((ARRAY['CASH'::character varying, 'TRAINING_BANK'::character varying])::text[])))`
- `payment_provider_method_check`: `CHECK ((((provider)::text = 'TRAINING_BANK'::text) = ((method)::text = 'ONLINE'::text)))`
- `payment_provider_provider_ref_key`: `UNIQUE (provider, provider_ref)`
- `payment_status_check`: `CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'PAID'::character varying, 'FAILED'::character varying, 'EXPIRED'::character varying, 'REFUNDED'::character varying])::text[])))`

<a id="order-promo"></a>

### order_db.promo

Промокоды (выключены решением владельца 29.12, таблица осталась).

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `code` | character varying | нет |  |
| `type` | character varying | нет |  |
| `value` | numeric | нет |  |
| `min_total` | numeric | нет | `0` |
| `starts_at` | timestamp with time zone | да |  |
| `ends_at` | timestamp with time zone | да |  |
| `usage_limit` | integer | да |  |
| `used_count` | integer | нет | `0` |
| `per_phone_limit` | integer | да |  |
| `scope` | character varying | нет |  |
| `venue_id` | bigint | да |  |
| `active` | boolean | нет | `true` |
| `version` | bigint | нет | `0` |

Ограничения:

- `promo_check`: `CHECK (((usage_limit IS NULL) OR (used_count <= usage_limit)))`
- `promo_check1`: `CHECK ((((scope)::text <> 'VENUE'::text) OR (venue_id IS NOT NULL)))`
- `promo_check2`: `CHECK ((((type)::text <> 'PERCENT'::text) OR (value <= (100)::numeric)))`
- `promo_check3`: `CHECK (((starts_at IS NULL) OR (ends_at IS NULL) OR (starts_at < ends_at)))`
- `promo_code_key`: `UNIQUE (code)`
- `promo_min_total_check`: `CHECK ((min_total >= (0)::numeric))`
- `promo_per_phone_limit_check`: `CHECK ((per_phone_limit >= 1))`
- `promo_scope_check`: `CHECK (((scope)::text = ANY ((ARRAY['ALL'::character varying, 'VENUE'::character varying, 'DELIVERY'::character varying])::text[])))`
- `promo_type_check`: `CHECK (((type)::text = ANY ((ARRAY['PERCENT'::character varying, 'FIXED'::character varying])::text[])))`
- `promo_usage_limit_check`: `CHECK ((usage_limit >= 1))`
- `promo_used_count_check`: `CHECK ((used_count >= 0))`
- `promo_value_check`: `CHECK ((value > (0)::numeric))`

<a id="order-promo-usage"></a>

### order_db.promo_usage

Использования промокодов (выключено).

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `promo_id` | bigint | нет |  |
| `order_id` | bigint | нет |  |
| `phone` | character varying | да |  |

Ограничения:

- `promo_usage_order_id_fkey`: `FOREIGN KEY (order_id) REFERENCES orders(id)`
- `promo_usage_order_id_key`: `UNIQUE (order_id)`
- `promo_usage_promo_id_fkey`: `FOREIGN KEY (promo_id) REFERENCES promo(id)`

<a id="order-push-subscription"></a>

### order_db.push_subscription

Подписки браузера на Web Push.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет | `nextval('push_subscription_id_seq'::regclass)` |
| `subject_type` | character varying | нет |  |
| `subject_token` | character varying | нет |  |
| `endpoint` | character varying | нет |  |
| `p256dh` | character varying | нет |  |
| `auth` | character varying | нет |  |
| `created_at` | timestamp with time zone | нет | `now()` |

Ограничения:

- `push_subscription_once`: `UNIQUE (subject_type, subject_token, endpoint)`
- `push_subscription_subject_type_check`: `CHECK (((subject_type)::text = ANY ((ARRAY['ORDER'::character varying, 'RESERVATION'::character varying])::text[])))`

<a id="order-review"></a>

### order_db.review

Отзывы на подзаказ (звёзды, текст), ответ менеджера, скрытие админом.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет | `nextval('review_id_seq'::regclass)` |
| `venue_order_id` | bigint | нет |  |
| `order_id` | bigint | нет |  |
| `customer_id` | bigint | нет |  |
| `venue_id` | bigint | нет |  |
| `stars` | smallint | нет |  |
| `text` | character varying | да |  |
| `reply` | character varying | да |  |
| `replied_at` | timestamp with time zone | да |  |
| `hidden` | boolean | нет | `false` |
| `created_at` | timestamp with time zone | нет | `now()` |

Ограничения:

- `review_order_id_fkey`: `FOREIGN KEY (order_id) REFERENCES orders(id)`
- `review_stars_check`: `CHECK (((stars >= 1) AND (stars <= 5)))`
- `review_venue_order_id_fkey`: `FOREIGN KEY (venue_order_id) REFERENCES venue_order(id)`
- `review_venue_order_id_key`: `UNIQUE (venue_order_id)`

<a id="order-saved-address"></a>

### order_db.saved_address

Сохранённые адреса доставки клиента.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `customer_id` | bigint | нет |  |
| `label` | character varying | да |  |
| `address` | character varying | нет |  |
| `landmark` | character varying | да |  |
| `entrance` | character varying | да |  |
| `floor` | character varying | да |  |
| `apartment` | character varying | да |  |
| `created_at` | timestamp with time zone | нет |  |

<a id="order-setting"></a>

### order_db.setting

Настройки order (ключ — значение): доставка, тайм-ауты оплаты, пороги предупреждений «Зала».

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `key` | character varying | нет |  |
| `value` | text | нет |  |

<a id="order-shift-break"></a>

### order_db.shift_break

Перерывы в смене сотрудника.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `shift_id` | bigint | нет |  |
| `started_at` | timestamp with time zone | нет |  |
| `ended_at` | timestamp with time zone | да |  |
| `substitute_user_id` | bigint | да |  |

Ограничения:

- `shift_break_shift_id_fkey`: `FOREIGN KEY (shift_id) REFERENCES staff_shift(id)`

<a id="order-staff-message"></a>

### order_db.staff_message

Сообщения чата сотрудников.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `from_user_id` | bigint | нет |  |
| `from_name` | character varying | нет |  |
| `to_user_id` | bigint | да |  |
| `text` | character varying | нет |  |
| `created_at` | timestamp with time zone | нет |  |

<a id="order-staff-request"></a>

### order_db.staff_request

Запросы и поручения: вызов гостя, счёт, пожелание, помощь, передача стола, задача от админа.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `type` | character varying | нет |  |
| `from_user_id` | bigint | да |  |
| `from_name` | character varying | да |  |
| `to_user_id` | bigint | да |  |
| `to_name` | character varying | да |  |
| `hall_id` | bigint | да |  |
| `visit_id` | bigint | да |  |
| `text` | character varying | да |  |
| `status` | character varying | нет |  |
| `created_at` | timestamp with time zone | нет |  |
| `resolved_at` | timestamp with time zone | да |  |
| `resolved_by` | bigint | да |  |
| `version` | bigint | нет | `0` |
| `due_at` | timestamp with time zone | да |  |

Ограничения:

- `staff_request_check`: `CHECK ((((type)::text <> 'HANDOVER'::text) OR ((visit_id IS NOT NULL) AND (to_user_id IS NOT NULL))))`
- `staff_request_check1`: `CHECK ((((status)::text = 'OPEN'::text) = (resolved_at IS NULL)))`
- `staff_request_guest_check`: `CHECK (((((type)::text ~~ 'GUEST\_%'::text) = (from_user_id IS NULL)) AND (((type)::text !~~ 'GUEST\_%'::text) OR (visit_id IS NOT NULL))))`
- `staff_request_status_check`: `CHECK (((status)::text = ANY ((ARRAY['OPEN'::character varying, 'ACCEPTED'::character varying, 'DECLINED'::character varying, 'EXPIRED'::character varying, 'DONE'::character varying])::text[])))`
- `staff_request_task_check`: `CHECK ((((type)::text <> 'TASK'::text) OR ((to_user_id IS NOT NULL) AND (due_at IS NOT NULL))))`
- `staff_request_type_check`: `CHECK (((type)::text = ANY ((ARRAY['HANDOVER'::character varying, 'HELP'::character varying, 'CALL_ADMIN'::character varying, 'EXTRA_STAFF'::character varying, 'ORDER_PROBLEM'::character varying, 'URGENT'::character varying, 'TASK'::character varying, 'GUEST_CALL'::character varying, 'GUEST_BILL'::character varying, 'GUEST_WISH'::character varying])::text[])))`
- `staff_request_visit_id_fkey`: `FOREIGN KEY (visit_id) REFERENCES table_visit(id)`

<a id="order-staff-shift"></a>

### order_db.staff_shift

Смены сотрудников (на смене / перерыв / закрыта).

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `user_id` | bigint | нет |  |
| `role` | character varying | нет |  |
| `hall_id` | bigint | да |  |
| `status` | character varying | нет |  |
| `started_at` | timestamp with time zone | нет |  |
| `ended_at` | timestamp with time zone | да |  |
| `version` | bigint | нет | `0` |
| `user_name` | character varying | да |  |

Ограничения:

- `staff_shift_check`: `CHECK ((((status)::text = 'CLOSED'::text) = (ended_at IS NOT NULL)))`
- `staff_shift_status_check`: `CHECK (((status)::text = ANY ((ARRAY['ON_SHIFT'::character varying, 'ON_BREAK'::character varying, 'CLOSED'::character varying])::text[])))`

<a id="order-status-history"></a>

### order_db.status_history

История смены статусов заказа и подзаказов.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `order_id` | bigint | нет |  |
| `venue_order_id` | bigint | да |  |
| `from_status` | character varying | да |  |
| `to_status` | character varying | нет |  |
| `changed_by` | character varying | нет |  |
| `changed_at` | timestamp with time zone | нет | `now()` |

Ограничения:

- `status_history_order_id_fkey`: `FOREIGN KEY (order_id) REFERENCES orders(id)`
- `status_history_venue_order_id_fkey`: `FOREIGN KEY (venue_order_id) REFERENCES venue_order(id)`

<a id="order-table-assignment"></a>

### order_db.table_assignment

Назначение столов официанту на смену.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `shift_id` | bigint | нет |  |
| `user_id` | bigint | нет |  |
| `hall_id` | bigint | нет |  |
| `table_number` | character varying | нет |  |
| `assigned_by` | bigint | нет |  |
| `from_at` | timestamp with time zone | нет |  |
| `to_at` | timestamp with time zone | да |  |

Ограничения:

- `table_assignment_shift_id_fkey`: `FOREIGN KEY (shift_id) REFERENCES staff_shift(id)`

<a id="order-table-visit"></a>

### order_db.table_visit

Визит (обслуживание стола): открыт → обслуживается → счёт → оплачен → уборка → закрыт.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `public_token` | character varying | нет |  |
| `hall_id` | bigint | нет |  |
| `table_number` | character varying | нет |  |
| `guests` | integer | да |  |
| `waiter_id` | bigint | нет |  |
| `status` | character varying | нет |  |
| `opened_at` | timestamp with time zone | нет |  |
| `bill_requested_at` | timestamp with time zone | да |  |
| `paid_at` | timestamp with time zone | да |  |
| `closed_at` | timestamp with time zone | да |  |
| `version` | bigint | нет | `0` |

Ограничения:

- `table_visit_guests_check`: `CHECK (((guests >= 1) AND (guests <= 100)))`
- `table_visit_public_token_key`: `UNIQUE (public_token)`
- `table_visit_status_check`: `CHECK (((status)::text = ANY ((ARRAY['OPEN'::character varying, 'SERVING'::character varying, 'BILL_REQUESTED'::character varying, 'PAID'::character varying, 'CLEANING'::character varying, 'CLOSED'::character varying])::text[])))`

<a id="order-tg-subscription"></a>

### order_db.tg_subscription

Подписки на уведомления в Telegram по заказу или брони.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет | `nextval('tg_subscription_id_seq'::regclass)` |
| `subject_type` | character varying | нет |  |
| `subject_token` | character varying | нет |  |
| `chat_id` | bigint | нет |  |
| `created_at` | timestamp with time zone | нет | `now()` |

Ограничения:

- `tg_subscription_once`: `UNIQUE (subject_type, subject_token, chat_id)`
- `tg_subscription_subject_type_check`: `CHECK (((subject_type)::text = ANY ((ARRAY['ORDER'::character varying, 'RESERVATION'::character varying])::text[])))`

<a id="order-venue-order"></a>

### order_db.venue_order

Подзаказ одной точки: статус кухни, время готовности, задержка, срочность, курс.

| Колонка | Тип | NULL | По умолчанию |
|---|---|---|---|
| `id` | bigint | нет |  |
| `order_id` | bigint | нет |  |
| `venue_id` | bigint | нет |  |
| `venue_name_kg` | character varying | нет |  |
| `venue_name_ru` | character varying | нет |  |
| `status` | character varying | нет |  |
| `prep_minutes` | integer | нет |  |
| `eta_minutes` | integer | да |  |
| `accepted_at` | timestamp with time zone | да |  |
| `ready_at` | timestamp with time zone | да |  |
| `handed_at` | timestamp with time zone | да |  |
| `subtotal` | numeric | нет |  |
| `cancel_reason` | character varying | да |  |
| `version` | bigint | нет | `0` |
| `eta_reason` | character varying | да |  |
| `delayed_at` | timestamp with time zone | да |  |
| `course` | integer | нет | `0` |
| `rush` | boolean | нет | `false` |

Ограничения:

- `venue_order_course_check`: `CHECK (((course >= 0) AND (course <= 3)))`
- `venue_order_eta_minutes_check`: `CHECK ((eta_minutes > 0))`
- `venue_order_order_id_fkey`: `FOREIGN KEY (order_id) REFERENCES orders(id)`
- `venue_order_order_id_venue_id_key`: `UNIQUE (order_id, venue_id)`
- `venue_order_prep_minutes_check`: `CHECK ((prep_minutes > 0))`
- `venue_order_status_check`: `CHECK (((status)::text = ANY ((ARRAY['AWAITING_PAYMENT'::character varying, 'SCHEDULED'::character varying, 'HELD'::character varying, 'NEW'::character varying, 'COOKING'::character varying, 'READY'::character varying, 'HANDED_OVER'::character varying, 'CANCELLED'::character varying])::text[])))`
- `venue_order_subtotal_check`: `CHECK ((subtotal >= (0)::numeric))`

