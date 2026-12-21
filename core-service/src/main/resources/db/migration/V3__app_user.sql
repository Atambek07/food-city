-- Пользователи: клиенты и персонал (ТЗ §4, §9; docs/db/core.md; ADR 0002).
-- hall_id — зал официанта (решение владельца 2026-12-21). Внешний ключ на hall добавит BK-03 вместе с таблицей hall.
CREATE TABLE app_user
(
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    phone         varchar     NOT NULL,
    email         varchar,
    name          varchar     NOT NULL,
    password_hash varchar     NOT NULL,
    role          varchar     NOT NULL,
    venue_id      bigint REFERENCES venue (id),
    hall_id       bigint,
    active        boolean     NOT NULL DEFAULT true,
    lang          varchar     NOT NULL DEFAULT 'ru',
    created_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT app_user_phone_uk UNIQUE (phone),
    CONSTRAINT app_user_email_uk UNIQUE (email),
    CONSTRAINT app_user_role_ck CHECK (role IN ('CUSTOMER', 'COOK', 'VENUE_MANAGER', 'WAITER', 'CASHIER', 'ADMIN')),
    CONSTRAINT app_user_lang_ck CHECK (lang IN ('kg', 'ru')),
    -- повар и менеджер привязаны к точке (ТЗ §4)
    CONSTRAINT app_user_venue_ck CHECK (role NOT IN ('COOK', 'VENUE_MANAGER') OR venue_id IS NOT NULL),
    -- официант работает в своём зале (решение владельца 2026-12-21)
    CONSTRAINT app_user_hall_ck CHECK (role <> 'WAITER' OR hall_id IS NOT NULL)
);
