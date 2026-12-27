-- R4a (ТЗ v1.0 §6.7): частичная и комбинированная оплата на месте — у заказа может быть несколько платежей
-- (часть картой, часть наличными, разные гости). Защита от двойного нажатия — уже не «один платёж на заказ»,
-- а Idempotency-Key запроса оплаты стола (один ключ → одна оплата заказа) и проверка остатка под блокировкой заказа.
DROP INDEX IF EXISTS payment_on_site_once;
ALTER TABLE payment ADD COLUMN idempotency_key varchar(64);
CREATE UNIQUE INDEX payment_order_idempotency_uk ON payment (order_id, idempotency_key) WHERE idempotency_key IS NOT NULL;
