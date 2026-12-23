-- AT-10b: core узнал об оплате депозита брони (POST /internal/reservations/{id}/deposit-paid ответил 204 или 409).
-- NULL у оплаченного депозита — core ещё не знает: планировщик повторяет вызов (core недоступен, 5xx, таймаут).
ALTER TABLE payment ADD COLUMN deposit_notified_at timestamptz;

CREATE INDEX payment_deposit_unnotified_idx ON payment (id)
    WHERE reservation_id IS NOT NULL AND status = 'PAID' AND deposit_notified_at IS NULL;
