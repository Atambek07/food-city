ALTER TABLE dining_table ADD COLUMN version bigint NOT NULL DEFAULT 0;

INSERT INTO setting (key, value) VALUES ('booking.buffer', '0'); -- ⚠ минуты, ТЗ §20 вопрос 13

ALTER TABLE reservation
    ADD COLUMN buffer_minutes int NOT NULL DEFAULT 0 CHECK (buffer_minutes >= 0),
    DROP CONSTRAINT reservation_table_no_overlap,
    DROP CONSTRAINT reservation_zone_no_overlap;
ALTER TABLE reservation DROP COLUMN period;
-- Сложение в UTC не зависит от часового пояса сессии (GENERATED требует IMMUTABLE).
ALTER TABLE reservation ADD COLUMN period tstzrange NOT NULL GENERATED ALWAYS AS (
    tstzrange(starts_at, ((ends_at AT TIME ZONE 'UTC') + make_interval(mins => buffer_minutes))
        AT TIME ZONE 'UTC', '[)')
) STORED;
ALTER TABLE reservation
    ADD CONSTRAINT reservation_table_no_overlap EXCLUDE USING gist (table_id WITH =, period WITH &&)
        WHERE (status IN ('AWAITING_DEPOSIT', 'PENDING', 'CONFIRMED', 'SEATED')),
    ADD CONSTRAINT reservation_zone_no_overlap EXCLUDE USING gist (zone_id WITH =, period WITH &&)
        WHERE (status IN ('AWAITING_DEPOSIT', 'PENDING', 'CONFIRMED', 'SEATED'));
