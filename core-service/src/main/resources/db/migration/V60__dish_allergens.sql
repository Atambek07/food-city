ALTER TABLE dish
    ADD COLUMN allergens text[] NOT NULL DEFAULT '{}',
    ADD COLUMN ingredients_kg varchar(1000),
    ADD COLUMN ingredients_ru varchar(1000),
    ADD COLUMN is_new boolean NOT NULL DEFAULT false,
    ADD COLUMN is_recommended boolean NOT NULL DEFAULT false;
