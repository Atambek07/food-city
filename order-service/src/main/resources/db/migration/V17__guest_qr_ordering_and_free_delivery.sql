-- R0 (ТЗ v1.0 §3, §6.11, decisions.md 27.12): официант — основной путь, гость за столом сам не заказывает;
-- бесплатная доставка от 1500 сом (master prompt). Порог меняем, только если админ не правил его вручную.
INSERT INTO setting (key, value)
VALUES ('guest.qr_ordering.enabled', 'false')
ON CONFLICT (key) DO NOTHING;

UPDATE setting SET value = '1500.00' WHERE key = 'delivery.free_from' AND value = '2000.00';
