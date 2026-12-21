-- Настройки core-service (ADR 0006, docs/settings.md). Значения по умолчанию из ТЗ §3, §6.6.
-- ⚠ = «временное, уточняется» в ТЗ: после ответа заведения меняются в админке или новой миграцией.
CREATE TABLE setting
(
    key   varchar PRIMARY KEY,
    value text NOT NULL
);

INSERT INTO setting (key, value)
VALUES ('workday.start', '05:00'),
       ('booking.min_advance', 'PT1H'),            -- ⚠
       ('booking.max_advance', 'P30D'),            -- ⚠
       ('booking.duration.default', 'PT2H'),       -- ⚠
       ('booking.duration.min', 'PT1H'),           -- ⚠
       ('booking.duration.max', 'PT6H'),           -- ⚠
       ('booking.no_show_after', 'PT30M'),         -- ⚠
       ('booking.deposit.min_guests', '8'),        -- ⚠
       ('booking.deposit.per_guest', '500.00'),    -- ⚠
       ('booking.deposit.refund_before', 'PT24H'), -- ⚠
       ('booking.deposit.pay_timeout', 'PT30M');
