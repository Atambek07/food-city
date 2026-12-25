-- Заказ без телефона (ТЗ §5 С7, баг AT-07-fix): кассир и официант оформляют за гостя без телефона. Гость сам —
-- только с телефоном (проверяет OrderService). Использование промокода без телефона — только у промокода без лимита
-- на телефон (проверяет PromoService).
ALTER TABLE orders ALTER COLUMN phone DROP NOT NULL;
ALTER TABLE promo_usage ALTER COLUMN phone DROP NOT NULL;
