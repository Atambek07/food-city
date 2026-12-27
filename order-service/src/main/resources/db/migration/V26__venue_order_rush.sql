-- R3c: приоритет подзаказа («Срочно»): ставит официант или администратор, кухня видит такие первыми
ALTER TABLE venue_order ADD COLUMN rush boolean NOT NULL DEFAULT false;
