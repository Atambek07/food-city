-- Баллы лояльности (ТЗ §6.9 [Э2], §9 loyalty_account/loyalty_tx, AT-14b-loyalty): только CUSTOMER, 1 балл = 1 сом.
-- Счёт создаётся при первом начислении; операции — журнал с суммой со знаком. Одна операция каждого типа на заказ
-- (UNIQUE): повторное событие не начислит, не спишет и не вернёт дважды. V9 промо, V10 Web Push, V11 отзывы.
CREATE TABLE loyalty_account (
    customer_id bigint         PRIMARY KEY,
    balance     numeric(10, 2) NOT NULL DEFAULT 0 CHECK (balance >= 0),
    updated_at  timestamptz    NOT NULL DEFAULT now()
);

CREATE TABLE loyalty_tx (
    id          bigserial PRIMARY KEY,
    customer_id bigint         NOT NULL REFERENCES loyalty_account (customer_id),
    order_id    bigint         NOT NULL REFERENCES orders (id),
    amount      numeric(10, 2) NOT NULL CHECK (amount <> 0),
    type        varchar(10)    NOT NULL CHECK (type IN ('EARN', 'SPEND', 'REFUND')),
    created_at  timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT loyalty_tx_once UNIQUE (order_id, type)
);

-- История клиента, новые сверху
CREATE INDEX loyalty_tx_customer_idx ON loyalty_tx (customer_id, id DESC);
