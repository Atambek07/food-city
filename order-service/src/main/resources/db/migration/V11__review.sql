-- Отзывы на подзаказ (ТЗ §6.10 [Э2], §9 review, AT-14b-reviews): после COMPLETED, 1–5 звёзд + текст, один на
-- подзаказ; ответ менеджера точки, скрытие админом. Рейтинг точки order пересчитывает и шлёт в core.
-- V9 — промокоды (AT-14a), V10 — Web Push (AT-14b-webpush): номера разные, порядок слияния любой (out-of-order).
CREATE TABLE review (
    id             bigserial PRIMARY KEY,
    venue_order_id bigint        NOT NULL UNIQUE REFERENCES venue_order (id),
    order_id       bigint        NOT NULL REFERENCES orders (id),
    customer_id    bigint        NOT NULL,
    venue_id       bigint        NOT NULL,
    stars          smallint      NOT NULL CHECK (stars BETWEEN 1 AND 5),
    text           varchar(1000),
    reply          varchar(1000),
    replied_at     timestamptz,
    hidden         boolean       NOT NULL DEFAULT false,
    created_at     timestamptz   NOT NULL DEFAULT now()
);

-- Лента точки (публичная и менеджера), новые сверху; пересчёт рейтинга по точке
CREATE INDEX review_venue_idx ON review (venue_id, created_at DESC);
