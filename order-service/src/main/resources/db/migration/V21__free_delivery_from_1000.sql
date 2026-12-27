-- Владелец 27.12 (вечер): бесплатная доставка по городу от 1000 сом (было 1500 из master prompt, V17).
-- Меняем, только если админ не правил порог вручную.
UPDATE setting SET value = '1000.00' WHERE key = 'delivery.free_from' AND value IN ('1500.00', '2000.00');
