-- Баннеры акций на главной (ТЗ §6.8, §9; BK-11). Ведёт только ADMIN, гость видит баннеры, активные сейчас.
-- Уже применённую миграцию не правим: любое изменение схемы — новый файл V<n>__....sql.
CREATE TABLE banner
(
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title_kg   varchar NOT NULL,
    title_ru   varchar NOT NULL,
    -- картинку файлом не загружаем, храним только ссылку на неё (вопрос в карточке BK-11)
    image_url  varchar NOT NULL,
    -- куда ведёт нажатие на баннер; может не быть
    link       varchar,
    -- период показа. Пустая граница — без ограничения с этой стороны, обе пустые — баннер виден всегда
    starts_at  timestamptz,
    ends_at    timestamptz,
    sort_order int     NOT NULL DEFAULT 0,
    -- конец строго позже начала. Если хотя бы одна граница пустая, проверка не мешает (NULL — не «ложь»).
    -- Понятный ответ 400 даёт проверка формы, CHECK — вторая линия защиты
    CONSTRAINT banner_period_ck CHECK (ends_at > starts_at)
);
