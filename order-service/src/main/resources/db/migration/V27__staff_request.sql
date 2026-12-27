-- R5a (ТЗ v1.0 §6.5): структурированные запросы сотрудников и передача стола с подтверждением.

-- имя сотрудника на смене: коллеге нужно выбрать, кому передать стол (имя приходит в JWT)
ALTER TABLE staff_shift ADD COLUMN user_name varchar(100);

CREATE TABLE staff_request
(
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    type         varchar(20)  NOT NULL
        CHECK (type IN ('HANDOVER', 'HELP', 'CALL_ADMIN', 'EXTRA_STAFF', 'ORDER_PROBLEM', 'URGENT')),
    from_user_id bigint       NOT NULL,           -- app_user.id в core (без FK между БД)
    from_name    varchar(100),
    to_user_id   bigint,                          -- null: всем на смене этого зала
    to_name      varchar(100),
    hall_id      bigint,
    visit_id     bigint REFERENCES table_visit (id),
    text         varchar(500),
    status       varchar(10)  NOT NULL CHECK (status IN ('OPEN', 'ACCEPTED', 'DECLINED', 'EXPIRED', 'DONE')),
    created_at   timestamptz  NOT NULL,
    resolved_at  timestamptz,
    resolved_by  bigint,
    version      bigint       NOT NULL DEFAULT 0,
    CHECK (type <> 'HANDOVER' OR (visit_id IS NOT NULL AND to_user_id IS NOT NULL)),
    CHECK ((status = 'OPEN') = (resolved_at IS NULL))
);
-- один открытый запрос на передачу стола: два «Передать» подряд не создают двух ответственных
CREATE UNIQUE INDEX staff_request_handover_open_uk ON staff_request (visit_id) WHERE type = 'HANDOVER' AND status = 'OPEN';
CREATE INDEX staff_request_open_idx ON staff_request (created_at) WHERE status = 'OPEN';

-- ⚠ сколько ждать подтверждения передачи стола (ТЗ §6.5 «N минут»); потом запрос просрочен, стол остаётся у прежнего
INSERT INTO setting (key, value)
VALUES ('staff.handover.timeout', 'PT10M')
ON CONFLICT (key) DO NOTHING;
