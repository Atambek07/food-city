-- Оплата на месте: официант у стола или кассир (ТЗ §3 «Оплата в зале», С6а, С7; решения AT-00 №12 и
-- «Оплачено у официанта и кассира»). Платёж провайдера CASH пишет способ и кто отметил.

-- Способ оплаты: наличные, карта, QR-терминал заведения (просто отметка) или онлайн (учебный банк)
ALTER TABLE payment ADD COLUMN method varchar(10);
UPDATE payment SET method = 'ONLINE';
ALTER TABLE payment ALTER COLUMN method SET NOT NULL;
ALTER TABLE payment ADD CONSTRAINT payment_method_check CHECK (method IN ('CASH', 'CARD', 'QR', 'ONLINE'));
-- провайдер и способ согласованы: учебный банк — только онлайн, на месте — только CASH/CARD/QR
ALTER TABLE payment ADD CONSTRAINT payment_provider_method_check
    CHECK ((provider = 'TRAINING_BANK') = (method = 'ONLINE'));

-- id сотрудника из JWT, который отметил «Оплачено» (у онлайн-платежа NULL)
ALTER TABLE payment ADD COLUMN paid_by varchar(50);

-- Оплата на месте одна на заказ: двойное нажатие или два официанта не создадут второй платёж
CREATE UNIQUE INDEX payment_on_site_once ON payment (order_id) WHERE provider = 'CASH';

-- Касса ищет по номеру за все дни: UNIQUE (business_date, number) по одному number не помогает
CREATE INDEX orders_number_idx ON orders (number, created_at DESC);
