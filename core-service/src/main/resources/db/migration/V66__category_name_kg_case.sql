-- 29.12 дизайн-критика гостя: кыргызские названия категорий пришли из меню ЗАГЛАВНЫМИ («ЭРТЕҢ МЕНЕНКИ ТАМАКТАР»),
-- русские — обычным регистром. Чипы KG выходили вдвое длиннее и «кричали». Приводим к виду «Эртең мененки тамактар»;
-- после « · » — снова с заглавной, как в русском («Экинчи тамактар · Вок»).
-- Трогаем только строки целиком заглавными: названия, которые менеджер уже правил вручную, остаются как есть.
UPDATE category
SET name_kg = CASE
        WHEN position(' · ' IN name_kg) > 0 THEN
            upper(left(lower(split_part(name_kg, ' · ', 1)), 1)) || substr(lower(split_part(name_kg, ' · ', 1)), 2)
                || ' · ' ||
            upper(left(lower(split_part(name_kg, ' · ', 2)), 1)) || substr(lower(split_part(name_kg, ' · ', 2)), 2)
        ELSE upper(left(lower(name_kg), 1)) || substr(lower(name_kg), 2)
    END
WHERE name_kg = upper(name_kg)
  AND name_kg <> lower(name_kg)
  -- только кириллица длиннее аббревиатуры: «BBQ» или «2GIS» не трогаем
  AND name_kg ~ '[А-ЯЁӨҮҢ]{4,}';
