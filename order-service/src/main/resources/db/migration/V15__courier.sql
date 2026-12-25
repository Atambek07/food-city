-- Справочник курьеров (ТЗ §6.5, §9 order_db; BK-09). V14 занят комбо (AT-14a).
-- Курьер — запись без входа в систему: его ведёт ADMIN, назначает на доставку кассир (AT-08).

CREATE TABLE courier
(
    id     bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name   varchar(100) NOT NULL,
    -- телефон Кыргызстана: +996 и 9 цифр (тот же формат проверяет форма, здесь — страховка)
    phone  varchar(13)  NOT NULL CONSTRAINT courier_phone_ck CHECK (phone ~ '^\+996[0-9]{9}$'),
    active boolean      NOT NULL DEFAULT true
);

-- FK, обещанный в V2. Без каскада: курьера, который возил доставки, база удалить не даст —
-- сервис отвечает 409 «выключите его» до удаления. Индекс delivery_courier_idx уже есть (V2).
ALTER TABLE delivery
    ADD CONSTRAINT delivery_courier_fk FOREIGN KEY (courier_id) REFERENCES courier (id);
