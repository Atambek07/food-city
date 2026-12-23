-- Заказы (ТЗ §6.3–6.4, §9 order_db, §10; docs/db/order.md, ADR 0005, decisions.md).
-- Ссылки на core_db (customer_id, venue_id, dish_id, reservation_id, hall_id) — без FK: это данные другого сервиса.

-- Номер F-NNNN: счётчик на рабочий день, атомарно через INSERT ... ON CONFLICT DO UPDATE ... RETURNING
CREATE TABLE order_counter
(
    business_date date PRIMARY KEY,
    last_number   int  NOT NULL DEFAULT 0
);

CREATE TABLE orders
(
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    number          int           NOT NULL,
    business_date   date          NOT NULL,
    public_token    varchar(32)   NOT NULL UNIQUE,
    customer_id     bigint,
    customer_name   varchar(100)  NOT NULL,
    phone           varchar(13)   NOT NULL,
    type            varchar(20)   NOT NULL CHECK (type IN ('DINE_IN', 'PICKUP', 'PREORDER', 'DELIVERY')),
    table_number    varchar(20),
    -- снимок зала стола: бар этажа и топик официанта (решение 2026-12-21)
    hall_id         bigint,
    serve_to_table  boolean       NOT NULL DEFAULT true,
    scheduled_at    timestamptz,
    reservation_id  bigint,
    status          varchar(20)   NOT NULL CHECK (status IN ('AWAITING_PAYMENT', 'ACTIVE', 'READY_FOR_DELIVERY',
                                                             'OUT_FOR_DELIVERY', 'COMPLETED', 'CANCELLED')),
    payment_method  varchar(10)   NOT NULL CHECK (payment_method IN ('CASH', 'ONLINE')),
    payment_status  varchar(10)   NOT NULL CHECK (payment_status IN ('UNPAID', 'PENDING', 'PAID', 'REFUNDED')),
    subtotal        numeric(10, 2) NOT NULL CHECK (subtotal >= 0),
    discount        numeric(10, 2) NOT NULL DEFAULT 0 CHECK (discount >= 0),
    points_used     numeric(10, 2) NOT NULL DEFAULT 0 CHECK (points_used >= 0),
    -- депозит брони, засчитанный в этот заказ (решение 2026-12-21)
    deposit_applied numeric(10, 2) NOT NULL DEFAULT 0 CHECK (deposit_applied >= 0),
    delivery_fee    numeric(10, 2) NOT NULL DEFAULT 0 CHECK (delivery_fee >= 0),
    total           numeric(10, 2) NOT NULL CHECK (total >= 0),
    promo_code      varchar(50),
    comment         varchar(500),
    cancel_reason   varchar(500),
    lang            varchar(2)    NOT NULL CHECK (lang IN ('kg', 'ru')),
    idempotency_key varchar(36) UNIQUE,
    -- SHA-256 тела запроса: повтор ключа с другим телом → 409
    request_hash    varchar(64),
    -- согласие на обработку данных (решение 2026-12-22)
    consent_at      timestamptz   NOT NULL,
    created_at      timestamptz   NOT NULL DEFAULT now(),
    version         bigint        NOT NULL DEFAULT 0,
    UNIQUE (business_date, number),
    CHECK (type <> 'DINE_IN' OR table_number IS NOT NULL),
    CHECK (type <> 'PREORDER' OR scheduled_at IS NOT NULL),
    CHECK (total = subtotal - discount - points_used - deposit_applied + delivery_fee)
);

CREATE INDEX orders_phone_idx ON orders (phone);
-- под лимиты неоплаченных заказов «на месте»: по телефону и по столу (зал + номер)
CREATE INDEX orders_unpaid_phone_idx ON orders (phone) WHERE payment_method = 'CASH' AND payment_status = 'UNPAID';
CREATE INDEX orders_unpaid_table_idx ON orders (hall_id, table_number)
    WHERE payment_method = 'CASH' AND payment_status = 'UNPAID';
CREATE INDEX orders_customer_idx ON orders (customer_id);
CREATE INDEX orders_reservation_idx ON orders (reservation_id);
CREATE INDEX orders_active_idx ON orders (status) WHERE status NOT IN ('COMPLETED', 'CANCELLED');
CREATE INDEX orders_preorder_idx ON orders (scheduled_at) WHERE type = 'PREORDER';

-- Адрес доставки (ТЗ §6.5). FK на courier добавит BK-09 вместе с таблицей курьеров
CREATE TABLE delivery
(
    order_id     bigint PRIMARY KEY REFERENCES orders (id),
    address      varchar(300) NOT NULL,
    landmark     varchar(200),
    entrance     varchar(20),
    floor        varchar(20),
    apartment    varchar(20),
    comment      varchar(500),
    courier_id   bigint,
    sent_at      timestamptz,
    delivered_at timestamptz
);

CREATE INDEX delivery_courier_idx ON delivery (courier_id);

CREATE TABLE venue_order
(
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id      bigint         NOT NULL REFERENCES orders (id),
    venue_id      bigint         NOT NULL,
    venue_name_kg varchar(200)   NOT NULL,
    venue_name_ru varchar(200)   NOT NULL,
    status        varchar(20)    NOT NULL CHECK (status IN ('AWAITING_PAYMENT', 'SCHEDULED', 'NEW', 'COOKING', 'READY',
                                                            'HANDED_OVER', 'CANCELLED')),
    -- самое долгое время готовки позиций (снимок quote): подсказка ETA повару и выпуск предзаказа на кухню
    prep_minutes  int            NOT NULL CHECK (prep_minutes > 0),
    eta_minutes   int CHECK (eta_minutes > 0),
    accepted_at   timestamptz,
    ready_at      timestamptz,
    handed_at     timestamptz,
    subtotal      numeric(10, 2) NOT NULL CHECK (subtotal >= 0),
    cancel_reason varchar(500),
    version       bigint         NOT NULL DEFAULT 0,
    UNIQUE (order_id, venue_id)
);

CREATE INDEX venue_order_venue_status_idx ON venue_order (venue_id, status);

CREATE TABLE order_item
(
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    venue_order_id bigint         NOT NULL REFERENCES venue_order (id),
    dish_id        bigint         NOT NULL,
    name_kg        varchar(200)   NOT NULL,
    name_ru        varchar(200)   NOT NULL,
    station        varchar(10)    NOT NULL CHECK (station IN ('HOT', 'COLD', 'GRILL', 'BAKERY', 'PIZZA', 'KITCHEN',
                                                              'BAR_1', 'BAR_2', 'BAR_3')),
    unit_price     numeric(10, 2) NOT NULL CHECK (unit_price >= 0),
    qty            int            NOT NULL CHECK (qty > 0),
    comment        varchar(500),
    line_total     numeric(10, 2) NOT NULL,
    -- повар цеха отметил позицию готовой (решение 2026-12-21)
    ready_at       timestamptz,
    CHECK (line_total = unit_price * qty)
);

CREATE INDEX order_item_venue_order_idx ON order_item (venue_order_id);
CREATE INDEX order_item_station_idx ON order_item (station);

-- Снимок модификаторов на обоих языках (решение AT-00 №19)
CREATE TABLE order_item_mod
(
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_item_id  bigint         NOT NULL REFERENCES order_item (id),
    group_name_kg  varchar(200)   NOT NULL,
    group_name_ru  varchar(200)   NOT NULL,
    option_name_kg varchar(200)   NOT NULL,
    option_name_ru varchar(200)   NOT NULL,
    price_delta    numeric(10, 2) NOT NULL
);

CREATE INDEX order_item_mod_item_idx ON order_item_mod (order_item_id);

CREATE TABLE status_history
(
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id       bigint      NOT NULL REFERENCES orders (id),
    venue_order_id bigint REFERENCES venue_order (id),
    from_status    varchar(20),
    to_status      varchar(20) NOT NULL,
    -- id сотрудника из JWT, GUEST или SYSTEM
    changed_by     varchar(50) NOT NULL,
    changed_at     timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX status_history_order_idx ON status_history (order_id);
