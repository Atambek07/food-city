-- Оплата и учебный банк (ТЗ §6.7, §9, §10; ADR 0003; docs/db/order.md; decisions.md №17, №20, №23–24).
-- Номер V4: V3 занимает AT-05 (кухня), миграции не пересекаются.

-- Платёж магазина. Заказ или депозит брони: ровно одно из order_id / reservation_id (решение 2026-12-21).
CREATE TABLE payment
(
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id        bigint REFERENCES orders (id),
    -- бронь живёт в core_db — без FK
    reservation_id  bigint,
    provider        varchar(20)    NOT NULL CHECK (provider IN ('CASH', 'TRAINING_BANK')),
    amount          numeric(10, 2) NOT NULL CHECK (amount > 0),
    -- частичная отмена возвращает только свою часть (решение №17)
    refunded_amount numeric(10, 2) NOT NULL DEFAULT 0 CHECK (refunded_amount >= 0 AND refunded_amount <= amount),
    status          varchar(10)    NOT NULL CHECK (status IN ('PENDING', 'PAID', 'FAILED', 'EXPIRED', 'REFUNDED')),
    -- id платежа у провайдера (в учебном банке — bank_payment.id)
    provider_ref    varchar(32),
    created_at      timestamptz    NOT NULL DEFAULT now(),
    paid_at         timestamptz,
    version         bigint         NOT NULL DEFAULT 0,
    CHECK (num_nonnulls(order_id, reservation_id) = 1),
    -- повторный callback не создаёт второй платёж
    UNIQUE (provider, provider_ref)
);

CREATE INDEX payment_order_idx ON payment (order_id);
CREATE INDEX payment_status_idx ON payment (status, created_at);
-- автоотмена неоплаченных онлайн-заказов через ⚠ payment.online.timeout
CREATE INDEX orders_awaiting_online_idx ON orders (created_at)
    WHERE payment_method = 'ONLINE' AND status = 'AWAITING_PAYMENT';

-- «База» учебного банка: ведёт себя как чужой сервис, связей с таблицами магазина нет (ADR 0003).
-- id — 128 случайных бит (base64url, 22 символа): ссылку /bank/pay/{id} не перебрать (решение 2026-12-22).
CREATE TABLE bank_payment
(
    id               varchar(22) PRIMARY KEY,
    merchant_ref     varchar(32)    NOT NULL,
    amount           numeric(10, 2) NOT NULL CHECK (amount > 0),
    refunded_amount  numeric(10, 2) NOT NULL DEFAULT 0 CHECK (refunded_amount >= 0 AND refunded_amount <= amount),
    status           varchar(10)    NOT NULL CHECK (status IN ('PENDING', 'PAID', 'FAILED', 'REFUNDED')),
    callback_url     varchar(300)   NOT NULL,
    -- NULL у PAID/FAILED — магазин ещё не принял callback, банк повторит
    callback_sent_at timestamptz,
    -- неудачные попытки доставки: после предела банк перестаёт повторять (ERROR в логе)
    callback_attempts int            NOT NULL DEFAULT 0,
    created_at       timestamptz    NOT NULL DEFAULT now(),
    version          bigint         NOT NULL DEFAULT 0
);

CREATE INDEX bank_payment_merchant_ref_idx ON bank_payment (merchant_ref);
CREATE INDEX bank_payment_unsent_idx ON bank_payment (created_at)
    WHERE callback_sent_at IS NULL AND status IN ('PAID', 'FAILED');
