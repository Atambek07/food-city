-- R4b: кассовая смена (ТЗ v1.0 §6.7, §9). Касса = кассир, пока нет справочника касс: одна открытая смена на кассира.
CREATE TABLE cash_shift
(
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    cashier_id    bigint         NOT NULL,
    opened_at     timestamptz    NOT NULL,
    opening_float numeric(10, 2) NOT NULL CHECK (opening_float >= 0),
    closed_at     timestamptz,
    -- при закрытии: расчёт системы и пересчитанные кассиром наличные
    expected      numeric(10, 2),
    counted       numeric(10, 2) CHECK (counted >= 0),
    version       bigint         NOT NULL DEFAULT 0,
    CHECK ((closed_at IS NULL) = (counted IS NULL) AND (closed_at IS NULL) = (expected IS NULL))
);

CREATE UNIQUE INDEX cash_shift_open_uk ON cash_shift (cashier_id) WHERE closed_at IS NULL;
CREATE INDEX cash_shift_opened_idx ON cash_shift (opened_at);

CREATE TABLE cash_movement
(
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shift_id   bigint         NOT NULL REFERENCES cash_shift (id),
    type       varchar(3)     NOT NULL CHECK (type IN ('IN', 'OUT')),
    amount     numeric(10, 2) NOT NULL CHECK (amount > 0),
    reason     varchar(200)   NOT NULL CHECK (length(btrim(reason)) > 0),
    created_at timestamptz    NOT NULL
);

CREATE INDEX cash_movement_shift_idx ON cash_movement (shift_id);
-- выручка смены: платежи кассира за время смены
CREATE INDEX payment_paid_by_idx ON payment (paid_by, paid_at) WHERE status = 'PAID';
