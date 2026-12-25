-- Промокоды [Э2] (ТЗ §6.8, §9; docs/db/order.md). V8 занят AT-10c.

CREATE TABLE promo
(
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- хранится в верхнем регистре
    code            varchar(50)    NOT NULL UNIQUE,
    type            varchar(10)    NOT NULL CHECK (type IN ('PERCENT', 'FIXED')),
    value           numeric(10, 2) NOT NULL CHECK (value > 0),
    min_total       numeric(10, 2) NOT NULL DEFAULT 0 CHECK (min_total >= 0),
    starts_at       timestamptz,
    ends_at         timestamptz,
    -- NULL = без лимита
    usage_limit     int CHECK (usage_limit >= 1),
    used_count      int            NOT NULL DEFAULT 0 CHECK (used_count >= 0),
    per_phone_limit int CHECK (per_phone_limit >= 1),
    scope           varchar(10)    NOT NULL CHECK (scope IN ('ALL', 'VENUE', 'DELIVERY')),
    -- точка в core_db, без FK
    venue_id        bigint,
    active          boolean        NOT NULL DEFAULT true,
    version         bigint         NOT NULL DEFAULT 0,
    -- атомарный лимит: UPDATE promo SET used_count = used_count + 1 WHERE id = ? AND (usage_limit IS NULL OR used_count < usage_limit)
    CHECK (usage_limit IS NULL OR used_count <= usage_limit),
    CHECK (scope <> 'VENUE' OR venue_id IS NOT NULL),
    CHECK (type <> 'PERCENT' OR value <= 100),
    CHECK (starts_at IS NULL OR ends_at IS NULL OR starts_at < ends_at)
);

CREATE TABLE promo_usage
(
    id       bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    promo_id bigint      NOT NULL REFERENCES promo (id),
    -- один промокод на заказ
    order_id bigint      NOT NULL UNIQUE REFERENCES orders (id),
    phone    varchar(13) NOT NULL
);

-- лимит на телефон
CREATE INDEX promo_usage_phone_idx ON promo_usage (promo_id, phone);
