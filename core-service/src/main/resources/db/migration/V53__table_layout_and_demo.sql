-- R0 (ТЗ v1.0 §6.8, §11.1): основа планировки зала и пометка демо-столов.
-- Координаты и размеры — в условных единицах плана этажа 0–1000 (редактор планировки R9 переводит их в экран).
ALTER TABLE dining_table
    ADD COLUMN seat_type varchar(20)
        CONSTRAINT dining_table_seat_type_ck CHECK (seat_type IN ('SOFA_4', 'CHAIRS_4', 'CHAIRS_2', 'ROUND_SOFA_4', 'WALL_SOFA_2')),
    ADD COLUMN shape     varchar(10)
        CONSTRAINT dining_table_shape_ck CHECK (shape IN ('RECT', 'ROUND')),
    ADD COLUMN pos_x     numeric(7, 2) CONSTRAINT dining_table_pos_x_ck CHECK (pos_x BETWEEN 0 AND 1000),
    ADD COLUMN pos_y     numeric(7, 2) CONSTRAINT dining_table_pos_y_ck CHECK (pos_y BETWEEN 0 AND 1000),
    ADD COLUMN rotation  integer  NOT NULL DEFAULT 0 CONSTRAINT dining_table_rotation_ck CHECK (rotation BETWEEN 0 AND 359),
    ADD COLUMN width     numeric(6, 2) CONSTRAINT dining_table_width_ck CHECK (width > 0 AND width <= 1000),
    ADD COLUMN height    numeric(6, 2) CONSTRAINT dining_table_height_ck CHECK (height > 0 AND height <= 1000),
    ADD COLUMN is_demo   boolean  NOT NULL DEFAULT false;

-- Реальной планировки ещё нет (ТЗ v1.0 §1.1, §20): все столы, заведённые до этой миграции, — демонстрационные
UPDATE dining_table SET is_demo = true;
