-- Меню точки: категории (разделы) и блюда (ТЗ §6.2, §9; BK-04).
-- Уже применённую миграцию не правим: любое изменение схемы — новый файл V<n>__....sql.
CREATE TABLE category
(
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    venue_id   bigint  NOT NULL,
    name_kg    varchar NOT NULL,
    name_ru    varchar NOT NULL,
    -- цех кухни, куда уходят блюда категории. У напитков NULL: бар выбирается по залу стола, не по категории
    station    varchar NULL,
    sort_order int     NOT NULL DEFAULT 0,
    CONSTRAINT category_venue_fk FOREIGN KEY (venue_id) REFERENCES venue (id),
    CONSTRAINT category_station_ck CHECK (station IN ('HOT', 'COLD', 'GRILL', 'BAKERY', 'PIZZA', 'KITCHEN'))
);

CREATE INDEX category_venue_sort_idx ON category (venue_id, sort_order);

-- Блюдо. Одинаковые блюда двух точек (Оливье, Борщ) — отдельные записи со своими ценами.
-- «Категория той же точки» проверяет сервис (ответ 400), в БД — обычный внешний ключ
CREATE TABLE dish
(
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    venue_id       bigint         NOT NULL,
    category_id    bigint         NOT NULL,
    name_kg        varchar        NOT NULL,
    name_ru        varchar        NOT NULL,
    description_kg text,
    description_ru text,
    image_url      varchar,
    -- деньги только numeric, не float: копейки не теряются (сом, KGS)
    price          numeric(10, 2) NOT NULL,
    -- вес или объём строкой как в меню («325/30 г»), без разбора на числа
    weight         varchar,
    prep_minutes   int            NOT NULL,
    -- «острое», «вегетарианское»; поиск по тегу — GIN-индекс ниже
    tags           text[]         NOT NULL DEFAULT '{}',
    available      boolean        NOT NULL DEFAULT true,
    -- расписание («завтраки до 12:00»). CHECK «оба пустые или оба заполнены» не утверждён — пока не добавляем
    available_from time           NULL,
    available_to   time           NULL,
    -- оптимистичная блокировка (@Version): PUT со старой версией → 409
    version        bigint         NOT NULL DEFAULT 0,
    CONSTRAINT dish_venue_fk FOREIGN KEY (venue_id) REFERENCES venue (id),
    CONSTRAINT dish_category_fk FOREIGN KEY (category_id) REFERENCES category (id),
    CONSTRAINT dish_price_ck CHECK (price >= 0),
    CONSTRAINT dish_prep_minutes_ck CHECK (prep_minutes > 0)
);

CREATE INDEX dish_venue_category_idx ON dish (venue_id, category_id);
CREATE INDEX dish_tags_idx ON dish USING GIN (tags);
