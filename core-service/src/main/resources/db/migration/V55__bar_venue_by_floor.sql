-- Владелец 27.12: бар относится к точке своего этажа — заказ с KESE → напитки в KESE, с Tez Tez → в Tez Tez;
-- готовит бармен этой точки. Меню напитков одно (точка drinks), при расчёте корзины позиции переходят к точке этажа.
-- «С собой», доставка, предзаказ — бар 1 этажа (ТЗ v0.4 §3) → KESE. Значения — slug точек, меняются в настройках.
INSERT INTO setting (key, value)
VALUES ('bar.drinks_venue', 'drinks'),
       ('bar.venue_by_floor', '1:kese,2:kese,3:tez-tez'),
       ('bar.default_venue', 'kese')
ON CONFLICT (key) DO NOTHING;
