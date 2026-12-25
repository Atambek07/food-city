-- Блюдо из комбо (AT-14a): снимок названия комбо KG/RU. Цена комбо — у первого блюда комбо, у остальных 0 + доплаты.
ALTER TABLE order_item
    ADD COLUMN combo_name_kg varchar(200),
    ADD COLUMN combo_name_ru varchar(200);
