-- R0 (ТЗ v1.0 §6.9, §14): журнал действий сотрудников. Запись — в той же транзакции, что и действие;
-- API только читает (GET /api/admin/audit), изменения и удаления через API нет.
CREATE TABLE audit_log
(
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- subject JWT сотрудника; null — системное действие (планировщик)
    actor_id   varchar(64),
    action     varchar(64) NOT NULL,
    entity     varchar(32) NOT NULL,
    entity_id  varchar(64),
    details    jsonb,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX audit_log_created_idx ON audit_log (created_at DESC);
CREATE INDEX audit_log_entity_idx ON audit_log (entity, entity_id);
CREATE INDEX audit_log_actor_idx ON audit_log (actor_id, created_at DESC);
