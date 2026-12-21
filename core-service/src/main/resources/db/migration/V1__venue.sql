-- Точки фуд-холла (ТЗ §6.1, §9; docs/db/core.md).
-- Уже применённую миграцию не правим: любое изменение схемы — новый файл V<n>__....sql.
CREATE TABLE venue
(
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    slug           varchar       NOT NULL,
    name_kg        varchar       NOT NULL,
    name_ru        varchar       NOT NULL,
    description_kg text,
    description_ru text,
    logo_url       varchar,
    cover_url      varchar,
    is_paused      boolean       NOT NULL DEFAULT false,
    sort_order     int           NOT NULL DEFAULT 0,
    rating_avg     numeric(3, 2) NOT NULL DEFAULT 0,
    rating_count   int           NOT NULL DEFAULT 0,
    -- slug — часть адреса /v/{slug}, двух одинаковых быть не может
    CONSTRAINT venue_slug_uk UNIQUE (slug)
);
