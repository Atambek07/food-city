-- R4b-2: наличные официанта идут в кассу (официант отдаёт деньги кассиру и несёт гостю сдачу — владелец 27.12).
-- Наличный платёж привязан к кассовой смене, в которую легли деньги; выручка смены считается по этой связи.
ALTER TABLE payment ADD COLUMN cash_shift_id bigint REFERENCES cash_shift (id);
CREATE INDEX payment_cash_shift_idx ON payment (cash_shift_id) WHERE cash_shift_id IS NOT NULL;

-- наличные кассиров, принятые после V24, — в их смены (по кассиру и времени, как считала V24)
UPDATE payment p SET cash_shift_id = s.id
FROM cash_shift s
WHERE p.method = 'CASH' AND p.paid_by = s.cashier_id::text AND p.paid_at >= s.opened_at
  AND (s.closed_at IS NULL OR p.paid_at <= s.closed_at);

-- имя кассира из токена: официант выбирает кассу, если открыто несколько
ALTER TABLE cash_shift ADD COLUMN cashier_name varchar(100);
