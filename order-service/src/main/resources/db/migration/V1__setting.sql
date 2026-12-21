-- Настройки order-service (ADR 0006, docs/settings.md). Значения по умолчанию из ТЗ §3, §6.4–6.9.
-- ⚠ = «временное, уточняется» в ТЗ: после ответа заведения меняются в админке или новой миграцией.
CREATE TABLE setting
(
    key   varchar PRIMARY KEY,
    value text NOT NULL
);

INSERT INTO setting (key, value)
VALUES ('workday.start', '05:00'),
       ('delivery.enabled', 'true'),
       ('delivery.fee', '150.00'),            -- ⚠
       ('delivery.free_from', '2000.00'),     -- ⚠
       ('delivery.min_total', '500.00'),      -- ⚠
       ('payment.online.timeout', 'PT15M'),   -- ⚠
       ('cashier.unpaid_per_phone', '1'),     -- ⚠
       ('order.number.prefix', 'F'),          -- ⚠
       ('order.number.digits', '4'),          -- ⚠
       ('loyalty.earn_rate', '0.03'),         -- ⚠ [Э2]
       ('loyalty.max_spend_share', '0.30');   -- ⚠ [Э2]
