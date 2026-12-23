-- Бронь: HTTP к order вне транзакций (ревью PR #16). Действие с депозитом выполняется после коммита и
-- повторяется планировщиком, пока order не ответит; момент перехода в PENDING — для честного снятия неподтверждённых.
ALTER TABLE reservation
    -- когда бронь стала PENDING: снимаем автоматически, только если у кассы было время подтвердить (H3)
    ADD COLUMN pending_since             timestamptz,
    -- что сделать с депозитом в order: REFUND — вернуть оплаченный, VOID — закрыть неоплаченный платёж
    ADD COLUMN deposit_action            varchar,
    ADD COLUMN deposit_action_attempts   int NOT NULL DEFAULT 0,
    -- order отказал (4xx) или попытки кончились: нужен человек
    ADD COLUMN deposit_action_failed_at  timestamptz,
    -- предзаказ отменённой брони ещё не отменён в order (повторяет планировщик, как депозит)
    ADD COLUMN preorder_cancel_pending   boolean NOT NULL DEFAULT false,
    ADD COLUMN preorder_cancel_attempts  int NOT NULL DEFAULT 0,
    ADD COLUMN preorder_cancel_failed_at timestamptz,
    ADD CONSTRAINT reservation_deposit_action_ck CHECK (deposit_action IN ('REFUND', 'VOID'));

UPDATE reservation SET pending_since = created_at WHERE status = 'PENDING';

CREATE INDEX reservation_deposit_action_idx ON reservation (deposit_action) WHERE deposit_action IS NOT NULL;
CREATE INDEX reservation_preorder_cancel_idx ON reservation (id) WHERE preorder_cancel_pending;
