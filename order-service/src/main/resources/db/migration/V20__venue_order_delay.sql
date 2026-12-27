-- R3 (ТЗ v1.0 §6.6, §9.3): кухня продлевает время готовности с причиной. Причина — для персонала (кухня, официант,
-- журнал действий), гостю показывается только новое время.
ALTER TABLE venue_order
    ADD COLUMN eta_reason varchar(200),
    ADD COLUMN delayed_at timestamptz;
