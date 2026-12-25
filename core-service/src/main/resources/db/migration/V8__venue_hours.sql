-- Часы работы точек по дням недели (ТЗ §9, BK-08). Одна строка на день, перерыв посреди дня не поддерживаем.
-- 24/7 = 00:00–24:00 каждый день, «до полуночи» = close_time 24:00: тип time в PostgreSQL хранит 24:00 (в Java его нет,
-- поэтому entity читает время строкой «HH:mm»). Дня нет в расписании — точка в этот день закрыта.
CREATE TABLE venue_hours
(
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    venue_id    bigint   NOT NULL,
    -- ISO: 1 = понедельник, 7 = воскресенье
    day_of_week smallint NOT NULL,
    open_time   time     NOT NULL,
    close_time  time     NOT NULL,
    -- часы — часть точки: удалили точку (в тестах) — удаляются и её часы
    CONSTRAINT venue_hours_venue_fk FOREIGN KEY (venue_id) REFERENCES venue (id) ON DELETE CASCADE,
    CONSTRAINT venue_hours_day_ck CHECK (day_of_week BETWEEN 1 AND 7),
    CONSTRAINT venue_hours_time_ck CHECK (open_time < close_time OR close_time = '24:00'),
    CONSTRAINT venue_hours_venue_day_uq UNIQUE (venue_id, day_of_week)
);

-- До BK-08 все точки считались открытыми (если не на паузе). Чтобы после миграции ничего не поменялось, существующим
-- точкам ставим 24/7 (решение Атамбека). Настоящие часы из ТЗ (Tez Tez 10:00–24:00) проставит seed BK-10.
-- Новая точка без часов — закрыта.
INSERT INTO venue_hours (venue_id, day_of_week, open_time, close_time)
SELECT venue.id, day.n, '00:00', '24:00'
FROM venue
         CROSS JOIN generate_series(1, 7) AS day(n);
