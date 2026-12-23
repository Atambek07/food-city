-- Залы (этажи) и столы фуд-холла (ТЗ §6.1, §9; BK-03).
-- Уже применённую миграцию не правим: любое изменение схемы — новый файл V<n>__....sql.
CREATE TABLE hall
(
    id       bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name_kg  varchar  NOT NULL,
    name_ru  varchar  NOT NULL,
    floor    smallint NOT NULL,
    -- «доступен для брони» (ТЗ §6.6). UNIQUE на floor («один зал на этаж») не утверждён — пока не добавляем
    bookable boolean  NOT NULL DEFAULT false
);

-- Зал официанта (V3__app_user.sql): внешний ключ появляется вместе с таблицей hall
ALTER TABLE app_user
    ADD CONSTRAINT app_user_hall_fk FOREIGN KEY (hall_id) REFERENCES hall (id);

-- Стол или место в зале. zone_id (зоны для брони) добавит AT-10 вместе с таблицей zone
CREATE TABLE dining_table
(
    id       bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    hall_id  bigint      NOT NULL,
    number   varchar     NOT NULL,
    capacity int         NOT NULL,
    -- секрет в QR на столе (/t/{token}): 24 случайных байта в base64url = 32 символа, не id и не номер стола
    qr_token varchar(32) NOT NULL,
    bookable boolean     NOT NULL DEFAULT false,
    active   boolean     NOT NULL DEFAULT true,
    CONSTRAINT dining_table_hall_fk FOREIGN KEY (hall_id) REFERENCES hall (id),
    CONSTRAINT dining_table_capacity_ck CHECK (capacity > 0),
    CONSTRAINT dining_table_qr_token_uk UNIQUE (qr_token),
    -- номер стола уникален внутри зала: «1-07» может быть только один на этаже.
    -- Индекс этого UNIQUE начинается с hall_id, поэтому отдельный индекс для «столы зала» не нужен
    CONSTRAINT dining_table_hall_number_uk UNIQUE (hall_id, number)
);
