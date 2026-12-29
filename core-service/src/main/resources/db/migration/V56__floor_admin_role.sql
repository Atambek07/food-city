-- Администратор этажа (решение 29.12): как официант, привязан к залу
ALTER TABLE app_user DROP CONSTRAINT app_user_role_ck;
ALTER TABLE app_user ADD CONSTRAINT app_user_role_ck
    CHECK (role IN ('CUSTOMER', 'COOK', 'VENUE_MANAGER', 'WAITER', 'CASHIER', 'ADMIN', 'FLOOR_ADMIN'));
ALTER TABLE app_user DROP CONSTRAINT app_user_hall_ck;
ALTER TABLE app_user ADD CONSTRAINT app_user_hall_ck CHECK (role NOT IN ('WAITER', 'FLOOR_ADMIN') OR hall_id IS NOT NULL);
