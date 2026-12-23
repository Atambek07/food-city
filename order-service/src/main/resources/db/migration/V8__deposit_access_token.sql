-- Токен брони у платежа депозита (AT-10c): гость открывает /pay/{id}?token=<токен брони>, как заказ — по publicToken.
-- У платежей заказов NULL; у старых депозитов тоже NULL — их страница оплаты недоступна (только учебные данные).
ALTER TABLE payment ADD COLUMN access_token varchar(32);
ALTER TABLE payment ADD CONSTRAINT payment_access_token_only_deposit CHECK (access_token IS NULL OR reservation_id IS NOT NULL);
