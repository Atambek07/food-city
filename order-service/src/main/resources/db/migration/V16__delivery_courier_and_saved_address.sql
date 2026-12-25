-- Доставка (ТЗ §6.5, С4; AT-08). V16: V14 — комбо (AT-14a), V15 — курьеры (BK-09), out-of-order включён.
-- Снимок курьера в доставке: гость видит имя и телефон после «В пути», даже если курьера потом выключат или удалят.
ALTER TABLE delivery
    ADD COLUMN courier_name  varchar(100),
    ADD COLUMN courier_phone varchar(20);

-- Сохранённые адреса клиента (ТЗ §9 saved_address): пишутся при заказе доставки клиентом, последние 5
CREATE TABLE saved_address
(
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    customer_id bigint       NOT NULL,
    label       varchar(50),
    address     varchar(300) NOT NULL,
    landmark    varchar(200),
    entrance    varchar(20),
    floor       varchar(20),
    apartment   varchar(20),
    created_at  timestamptz  NOT NULL
);

CREATE INDEX saved_address_customer_idx ON saved_address (customer_id, created_at DESC);
