ALTER TABLE orders ADD COLUMN source varchar(10) NOT NULL DEFAULT 'WEB'
    CHECK (source IN ('WEB', 'QR', 'STAFF', 'GLOVO', 'YANDEX')),
    ADD COLUMN external_ref varchar(64);

UPDATE orders o SET source = CASE
    WHEN o.customer_id IS NULL AND EXISTS (
        SELECT 1 FROM status_history h WHERE h.order_id = o.id AND h.venue_order_id IS NULL
        AND h.from_status IS NULL AND h.changed_by NOT IN ('GUEST', 'SYSTEM')
    ) THEN 'STAFF'
    WHEN o.type = 'DINE_IN' AND o.table_number IS NOT NULL THEN 'QR'
    ELSE 'WEB' END;

CREATE UNIQUE INDEX orders_external_ref_unique ON orders (source, external_ref) WHERE external_ref IS NOT NULL;

ALTER TABLE orders DROP CONSTRAINT orders_payment_method_check,
    ADD CONSTRAINT orders_payment_method_check CHECK (payment_method IN ('CASH', 'ONLINE', 'AGGREGATOR'));
ALTER TABLE payment DROP CONSTRAINT payment_method_check,
    ADD CONSTRAINT payment_method_check CHECK (method IN ('CASH', 'CARD', 'QR', 'ONLINE', 'AGGREGATOR'));

-- При ручной регистрации кассир не подтверждает согласие за гостя.
ALTER TABLE orders ALTER COLUMN consent_at DROP NOT NULL,
    ADD CONSTRAINT orders_consent_check CHECK (consent_at IS NOT NULL OR source IN ('GLOVO', 'YANDEX'));
