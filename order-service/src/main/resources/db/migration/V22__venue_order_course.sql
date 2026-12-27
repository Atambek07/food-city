-- R3b (ТЗ v1.0 §6.4, §6.6): подача курсами. Каждый курс точки — отдельный подзаказ; курс > 0 ждёт в статусе HELD
-- (кухня его не видит), пока официант не нажмёт «Подать курс» → NEW. Курс 0 — сразу (как раньше).
ALTER TABLE venue_order ADD COLUMN course integer NOT NULL DEFAULT 0 CHECK (course BETWEEN 0 AND 3);

-- имя CHECK из V2 выдал PostgreSQL; ищем его по таблице и колонке, а не угадываем
DO $$
DECLARE c text;
BEGIN
    SELECT con.conname INTO c FROM pg_constraint con
    JOIN pg_attribute a ON a.attrelid = con.conrelid AND a.attnum = ANY (con.conkey)
    WHERE con.conrelid = 'venue_order'::regclass AND con.contype = 'c' AND a.attname = 'status';
    IF c IS NOT NULL THEN
        EXECUTE format('ALTER TABLE venue_order DROP CONSTRAINT %I', c);
    END IF;
END $$;
ALTER TABLE venue_order ADD CONSTRAINT venue_order_status_check CHECK (status IN
    ('AWAITING_PAYMENT', 'SCHEDULED', 'HELD', 'NEW', 'COOKING', 'READY', 'HANDED_OVER', 'CANCELLED'));
