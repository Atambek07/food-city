-- Зоны и брони (ТЗ §6.6, §9; ADR 0004; decisions.md №25, «Решения владельца 2026-12-22 (бронь)»; AT-10).
-- Номера AT-10 начинаются с V50 (decisions 2026-12-24): V5…V9 идут параллельно, out-of-order включён в application.yml.

-- btree_gist нужен для «table_id WITH =» внутри gist-индекса EXCLUDE
CREATE EXTENSION IF NOT EXISTS btree_gist;

-- Зона — группа столов, бронируется целиком (банкет). Депозит для зоны обязателен (ТЗ §6.6)
CREATE TABLE zone
(
    id       bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    hall_id  bigint  NOT NULL REFERENCES hall (id),
    name_kg  varchar NOT NULL,
    name_ru  varchar NOT NULL,
    capacity int     NOT NULL,
    CONSTRAINT zone_capacity_ck CHECK (capacity > 0)
);
CREATE INDEX zone_hall_idx ON zone (hall_id);

-- Стол может входить в зону (V4__hall_and_table.sql оставил место под эту колонку)
ALTER TABLE dining_table
    ADD COLUMN zone_id bigint REFERENCES zone (id);
CREATE INDEX dining_table_zone_idx ON dining_table (zone_id);

CREATE TABLE reservation
(
    id                    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- секрет ссылки /b/{token}: 24 случайных байта base64url = 32 символа (схема Token)
    public_token          varchar(32)  NOT NULL,
    hall_id               bigint       NOT NULL REFERENCES hall (id),
    table_id              bigint REFERENCES dining_table (id),
    zone_id               bigint REFERENCES zone (id),
    starts_at             timestamptz  NOT NULL,
    ends_at               timestamptz  NOT NULL,
    -- период [начало, конец) считает сама БД: Hibernate его не пишет, EXCLUDE и поиск свободных — по нему
    period                tstzrange    NOT NULL GENERATED ALWAYS AS (tstzrange(starts_at, ends_at, '[)')) STORED,
    guests                int          NOT NULL,
    occasion              varchar(100),
    customer_id           bigint REFERENCES app_user (id),
    name                  varchar(100) NOT NULL,
    phone                 varchar(13)  NOT NULL,
    comment               varchar(500),
    lang                  varchar      NOT NULL DEFAULT 'ru',
    status                varchar      NOT NULL,
    cancel_reason         varchar(500),
    -- депозит (decisions 2026-12-21, AT-00 №23–24): сумма — снимок настроек на момент брони, платёж живёт в order_db
    deposit_amount        numeric(10, 2),
    deposit_payment_id    bigint,
    deposit_paid_at       timestamptz,
    deposit_refunded_at   timestamptz,
    -- предзаказ к брони: заказ PREORDER в order_db (без FK — другая база)
    preorder_order_id     bigint,
    preorder_order_token  varchar(32),
    -- согласие на обработку данных (решение оркестратора по критике дизайна v2)
    consent_at            timestamptz  NOT NULL,
    reminded_at           timestamptz,
    created_at            timestamptz  NOT NULL DEFAULT now(),
    version               bigint       NOT NULL DEFAULT 0,
    CONSTRAINT reservation_public_token_uk UNIQUE (public_token),
    CONSTRAINT reservation_guests_ck CHECK (guests > 0),
    CONSTRAINT reservation_period_ck CHECK (ends_at > starts_at),
    CONSTRAINT reservation_lang_ck CHECK (lang IN ('kg', 'ru')),
    CONSTRAINT reservation_status_ck CHECK (status IN
        ('AWAITING_DEPOSIT', 'PENDING', 'CONFIRMED', 'SEATED', 'COMPLETED', 'CANCELLED', 'NO_SHOW')),
    -- бронь — либо стол, либо зона (decisions №25)
    CONSTRAINT reservation_target_ck CHECK (num_nonnulls(table_id, zone_id) = 1),
    CONSTRAINT reservation_deposit_ck CHECK (deposit_amount IS NULL OR deposit_amount > 0),
    -- запрет пересечений (ТЗ §9, ADR 0004). AWAITING_DEPOSIT тоже держит место (decisions №25)
    CONSTRAINT reservation_table_no_overlap EXCLUDE USING gist (table_id WITH =, period WITH &&)
        WHERE (status IN ('AWAITING_DEPOSIT', 'PENDING', 'CONFIRMED', 'SEATED')),
    CONSTRAINT reservation_zone_no_overlap EXCLUDE USING gist (zone_id WITH =, period WITH &&)
        WHERE (status IN ('AWAITING_DEPOSIT', 'PENDING', 'CONFIRMED', 'SEATED'))
);
-- планировщик и «брони на день» у кассира
CREATE INDEX reservation_status_start_idx ON reservation (status, starts_at);
CREATE INDEX reservation_customer_idx ON reservation (customer_id);
-- лимит 2 активные брони на телефон
CREATE INDEX reservation_phone_idx ON reservation (phone);

-- Неподтверждённая PENDING-бронь снимается за 1 ч до начала (решение владельца 2026-12-22 «Спам бронями»);
-- напоминание о брони за 1 ч (ТЗ §12) ⚠ — время задаёт core, текст order без числа часов (контракт AT-11)
INSERT INTO setting (key, value)
VALUES ('booking.pending_cancel_before', 'PT1H'),
       ('booking.reminder_before', 'PT1H'); -- ⚠
