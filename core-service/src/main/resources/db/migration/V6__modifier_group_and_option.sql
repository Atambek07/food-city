-- Модификаторы блюд: группы выбора («Каша: рисовая/пшённая», «Добавки к чаю») и их варианты (ТЗ §6.2, §9; BK-05).
-- Правила структуры проверяет сервис (понятный ответ 400), CHECK в БД — вторая линия защиты.
-- Удалили блюдо — его группы и варианты удаляются вместе с ним (ON DELETE CASCADE, решение Атамбека 2026-12-24)
CREATE TABLE modifier_group
(
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    dish_id    bigint  NOT NULL,
    name_kg    varchar NOT NULL,
    name_ru    varchar NOT NULL,
    -- SINGLE — ровно один вариант (вкус, объём), MULTI — несколько (добавки)
    type       varchar NOT NULL,
    -- сколько вариантов гость обязан / может выбрать
    min_select int     NOT NULL,
    max_select int     NOT NULL,
    required   boolean NOT NULL,
    sort_order int     NOT NULL DEFAULT 0,
    CONSTRAINT modifier_group_dish_fk FOREIGN KEY (dish_id) REFERENCES dish (id) ON DELETE CASCADE,
    CONSTRAINT modifier_group_type_ck CHECK (type IN ('SINGLE', 'MULTI')),
    CONSTRAINT modifier_group_min_ck CHECK (min_select >= 0),
    CONSTRAINT modifier_group_max_ck CHECK (max_select >= 1),
    CONSTRAINT modifier_group_single_ck CHECK (type <> 'SINGLE' OR max_select = 1),
    CONSTRAINT modifier_group_min_max_ck CHECK (min_select <= max_select),
    CONSTRAINT modifier_group_required_ck CHECK (NOT required OR min_select >= 1)
);

CREATE INDEX modifier_group_dish_idx ON modifier_group (dish_id);

-- Вариант группы. price_delta — доплата к цене блюда (0 — выбор без доплаты)
CREATE TABLE modifier_option
(
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    group_id    bigint         NOT NULL,
    name_kg     varchar        NOT NULL,
    name_ru     varchar        NOT NULL,
    price_delta numeric(10, 2) NOT NULL DEFAULT 0,
    -- стоп-лист варианта: кончилась мята — available = false
    available   boolean        NOT NULL DEFAULT true,
    sort_order  int            NOT NULL DEFAULT 0,
    CONSTRAINT modifier_option_group_fk FOREIGN KEY (group_id) REFERENCES modifier_group (id) ON DELETE CASCADE,
    CONSTRAINT modifier_option_price_delta_ck CHECK (price_delta >= 0)
);

CREATE INDEX modifier_option_group_idx ON modifier_option (group_id);
