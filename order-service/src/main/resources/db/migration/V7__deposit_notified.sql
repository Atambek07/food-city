-- AT-10b: бронь на стороне order.

-- Сообщение core об оплате депозита (POST /internal/reservations/{id}/deposit-paid). deposit_notified_at — core
-- ответил (204 или 409 отмены); пока NULL, планировщик шлёт снова не раньше deposit_next_retry_at (бэкофф 1, 2, 5,
-- 10, 30, далее 60 мин) бесконечно: деньги гостя важнее. deposit_notify_failed_at ставится один раз на 60-й
-- попытке (сигнал «нужен человек»), повторы после этого продолжаются раз в час.
ALTER TABLE payment
    ADD COLUMN deposit_notified_at      timestamptz,
    ADD COLUMN deposit_notify_attempts  int NOT NULL DEFAULT 0,
    ADD COLUMN deposit_next_retry_at    timestamptz,
    ADD COLUMN deposit_notify_failed_at timestamptz;

-- Страховка для локальных БД: депозиты, оплаченные до V7, повторно в core не шлём (в проде данных нет).
UPDATE payment SET deposit_notified_at = coalesce(paid_at, now())
WHERE reservation_id IS NOT NULL AND status = 'PAID';

CREATE INDEX payment_deposit_unnotified_idx ON payment (id)
    WHERE reservation_id IS NOT NULL AND status = 'PAID' AND deposit_notified_at IS NULL;

-- Один живой предзаказ на бронь (отменённый не мешает новому).
CREATE UNIQUE INDEX orders_one_preorder_per_reservation ON orders (reservation_id)
    WHERE reservation_id IS NOT NULL AND status <> 'CANCELLED';
