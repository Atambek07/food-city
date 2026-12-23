-- Подписки гостя на уведомления в Telegram (ТЗ §9, §12; docs/db/order.md): /start <token> у бота.
-- subject_token — publicToken заказа или (subject_type = RESERVATION) токен брони из core; связи с orders нет
-- намеренно: бронь живёт в core_db, а уведомления о ней приходят через POST /internal/notify (AT-10).
CREATE TABLE tg_subscription (
    id            bigserial PRIMARY KEY,
    subject_type  varchar(12) NOT NULL CHECK (subject_type IN ('ORDER', 'RESERVATION')),
    subject_token varchar(64) NOT NULL,
    chat_id       bigint      NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    -- повторный /start не дублирует подписку; индекс заодно служит рассылке по (subject_type, subject_token)
    CONSTRAINT tg_subscription_once UNIQUE (subject_type, subject_token, chat_id)
);

-- Лимит подписок на чат и /stop ищут по chat_id
CREATE INDEX tg_subscription_chat_idx ON tg_subscription (chat_id);

-- Повтор POST /internal/notify от core (ретрай) не шлёт гостю дубль: ключ «токен брони + событие + дата».
-- Старые ключи удаляет та же задача, что чистит подписки (хранятся двое суток).
CREATE TABLE notify_dedup (
    dedup_key  varchar(120) PRIMARY KEY,
    created_at timestamptz  NOT NULL DEFAULT now()
);

-- Подписка живёт не дольше этого срока, потом удаляется (ретенция, по ревью AT-11)
INSERT INTO setting (key, value)
VALUES ('telegram.subscription.retention', 'P30D'); -- ⚠
