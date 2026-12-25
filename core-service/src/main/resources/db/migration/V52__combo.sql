-- Комбо (ТЗ §6.2, §9; AT-14a): фиксированная цена, слоты с выбором блюда, окно времени («бизнес-ланч 12:00–15:00»).
-- Номер V52 — из диапазона Атамбека (V8+ у Бекболота), out-of-order включён.
CREATE TABLE combo
(
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    venue_id    bigint         NOT NULL REFERENCES venue (id),
    name_kg     varchar        NOT NULL,
    name_ru     varchar        NOT NULL,
    price       numeric(10, 2) NOT NULL,
    -- окно как у блюда (BK-07): пусто — весь день, from > to — через полночь
    active_from time,
    active_to   time,
    image_url   varchar,
    CONSTRAINT combo_price_ck CHECK (price > 0),
    CONSTRAINT combo_window_ck CHECK (active_from IS NULL OR active_to IS NULL OR active_from <> active_to)
);

CREATE INDEX combo_venue_idx ON combo (venue_id);

-- Слот: «Пицца», «Напиток» — гость выбирает одно блюдо из списка слота
CREATE TABLE combo_slot
(
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    combo_id   bigint  NOT NULL REFERENCES combo (id) ON DELETE CASCADE,
    name_kg    varchar NOT NULL,
    name_ru    varchar NOT NULL,
    sort_order int     NOT NULL DEFAULT 0
);

CREATE INDEX combo_slot_combo_idx ON combo_slot (combo_id);

-- Удалили блюдо — оно пропадает из слота; слот без блюд прячет комбо из меню (проверяет сервис)
CREATE TABLE combo_slot_dish
(
    id      bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    slot_id bigint NOT NULL REFERENCES combo_slot (id) ON DELETE CASCADE,
    dish_id bigint NOT NULL REFERENCES dish (id) ON DELETE CASCADE,
    CONSTRAINT combo_slot_dish_uq UNIQUE (slot_id, dish_id)
);

CREATE INDEX combo_slot_dish_dish_idx ON combo_slot_dish (dish_id);
