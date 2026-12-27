-- R1 (ТЗ v1.0 §6.3, §6.4, §9.6): смены сотрудников и обслуживание стола (визит).
-- Смены живут в order-service (решение 27.12): правило «нельзя закончить смену с открытыми столами» опирается на визиты.

CREATE TABLE staff_shift
(
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    bigint      NOT NULL,          -- app_user.id в core (без FK между БД)
    role       varchar(20) NOT NULL,
    hall_id    bigint,                        -- зал официанта на момент начала смены
    status     varchar(10) NOT NULL CHECK (status IN ('ON_SHIFT', 'ON_BREAK', 'CLOSED')),
    started_at timestamptz NOT NULL,
    ended_at   timestamptz,
    version    bigint      NOT NULL DEFAULT 0,
    CHECK ((status = 'CLOSED') = (ended_at IS NOT NULL))
);
-- одна незакрытая смена на сотрудника: защита от двойного «Начать смену» на двух телефонах
CREATE UNIQUE INDEX staff_shift_open_uk ON staff_shift (user_id) WHERE status <> 'CLOSED';
CREATE INDEX staff_shift_started_idx ON staff_shift (started_at DESC);

CREATE TABLE shift_break
(
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shift_id   bigint      NOT NULL REFERENCES staff_shift (id),
    started_at timestamptz NOT NULL,
    ended_at   timestamptz
);
CREATE UNIQUE INDEX shift_break_open_uk ON shift_break (shift_id) WHERE ended_at IS NULL;

CREATE TABLE table_visit
(
    id                bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    public_token      varchar(32) NOT NULL UNIQUE,  -- для гостя по QR (этап R7)
    hall_id           bigint      NOT NULL,
    table_number      varchar(20) NOT NULL,
    guests            int CHECK (guests BETWEEN 1 AND 100),  -- null: не указали (стол открыт заказом официанта)
    waiter_id         bigint      NOT NULL,         -- ответственный официант (app_user.id в core)
    status            varchar(16) NOT NULL
        CHECK (status IN ('OPEN', 'SERVING', 'BILL_REQUESTED', 'PAID', 'CLEANING', 'CLOSED')),
    opened_at         timestamptz NOT NULL,
    bill_requested_at timestamptz,
    paid_at           timestamptz,
    closed_at         timestamptz,
    version           bigint      NOT NULL DEFAULT 0
);
-- на столе один незакрытый визит: второй официант не откроет занятый стол
CREATE UNIQUE INDEX table_visit_active_uk ON table_visit (hall_id, table_number) WHERE status <> 'CLOSED';
CREATE INDEX table_visit_waiter_idx ON table_visit (waiter_id) WHERE status <> 'CLOSED';

ALTER TABLE orders ADD COLUMN visit_id bigint REFERENCES table_visit (id);
CREATE INDEX orders_visit_idx ON orders (visit_id);
