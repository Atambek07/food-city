-- R7 (ТЗ v1.0 §6.8, master prompt §10): гость по QR стола зовёт официанта, просит счёт, оставляет пожелание.
-- Обращение гостя — запрос в staff_request без отправителя-сотрудника: официант и «Зал» видят его там же, где запросы коллег.
ALTER TABLE staff_request ALTER COLUMN from_user_id DROP NOT NULL,
    DROP CONSTRAINT staff_request_type_check,
    ADD CONSTRAINT staff_request_type_check
        CHECK (type IN ('HANDOVER', 'HELP', 'CALL_ADMIN', 'EXTRA_STAFF', 'ORDER_PROBLEM', 'URGENT', 'TASK',
                        'GUEST_CALL', 'GUEST_BILL', 'GUEST_WISH')),
    -- от гостя — всегда к визиту; без отправителя — только от гостя
    ADD CONSTRAINT staff_request_guest_check
        CHECK ((type LIKE 'GUEST\_%') = (from_user_id IS NULL) AND (type NOT LIKE 'GUEST\_%' OR visit_id IS NOT NULL));

-- один открытый вызов и один открытый запрос счёта на визит: повторное нажатие не создаёт второго
CREATE UNIQUE INDEX staff_request_guest_open_uk ON staff_request (visit_id, type)
    WHERE type IN ('GUEST_CALL', 'GUEST_BILL') AND status = 'OPEN';

-- ⚠ значения задаст владелец: пауза между обращениями одного типа; когда вызов гостя критичен в «Зале»
INSERT INTO setting (key, value) VALUES
    ('guest.call.cooldown', 'PT2M'),
    ('alert.guest_wait', 'PT3M')
ON CONFLICT (key) DO NOTHING;
