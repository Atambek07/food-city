-- R6: поручения администратора — тип TASK в запросах сотрудников (ASSIGNED=OPEN → ACCEPTED → DONE; DECLINED), срок
ALTER TABLE staff_request DROP CONSTRAINT staff_request_type_check,
    ADD CONSTRAINT staff_request_type_check
        CHECK (type IN ('HANDOVER', 'HELP', 'CALL_ADMIN', 'EXTRA_STAFF', 'ORDER_PROBLEM', 'URGENT', 'TASK')),
    ADD COLUMN due_at timestamptz,
    ADD CONSTRAINT staff_request_task_check CHECK (type <> 'TASK' OR (to_user_id IS NOT NULL AND due_at IS NOT NULL));

-- Пороги предупреждений «Зала» (ТЗ v1.0 §6.7, §20 в.8) ⚠ — значения задаст владелец
INSERT INTO setting (key, value) VALUES
    ('alert.bill_wait', 'PT5M'),
    ('alert.ready_wait', 'PT5M'),
    ('alert.no_order_wait', 'PT10M'),
    ('alert.waiter_max_tables', '8'),
    ('staff.task.timeout', 'PT15M')
ON CONFLICT (key) DO NOTHING;
