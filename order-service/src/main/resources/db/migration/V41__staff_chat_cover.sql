CREATE TABLE staff_message (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    from_user_id bigint NOT NULL,
    from_name varchar(100) NOT NULL,
    to_user_id bigint,
    text varchar(1000) NOT NULL,
    created_at timestamptz NOT NULL
);

CREATE INDEX staff_message_day ON staff_message (created_at, id);

ALTER TABLE shift_break ADD COLUMN substitute_user_id bigint;
CREATE INDEX shift_break_cover ON shift_break (substitute_user_id) WHERE ended_at IS NULL;
