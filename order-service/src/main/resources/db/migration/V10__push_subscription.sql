-- Подписки браузеров на Web Push (ТЗ §9 push_subscription, §12 [Э2], AT-14b-webpush): PushSubscription.toJSON()
-- со страницы заказа (/o/{token}) или брони (/b/{token}). subject_token — publicToken заказа или токен брони из core
-- (связи с orders нет намеренно, как у tg_subscription). V9 занят промокодами (AT-14a, PR #24).
CREATE TABLE push_subscription (
    id            bigserial PRIMARY KEY,
    subject_type  varchar(12)   NOT NULL CHECK (subject_type IN ('ORDER', 'RESERVATION')),
    subject_token varchar(64)   NOT NULL,
    endpoint      varchar(1000) NOT NULL,
    p256dh        varchar(200)  NOT NULL,
    auth          varchar(100)  NOT NULL,
    created_at    timestamptz   NOT NULL DEFAULT now(),
    -- повторная подписка того же браузера не дублирует; индекс заодно служит рассылке по (subject_type, subject_token)
    CONSTRAINT push_subscription_once UNIQUE (subject_type, subject_token, endpoint)
);
