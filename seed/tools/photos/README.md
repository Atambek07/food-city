# Фото блюд: как добавить

Шаблон стиля (одинаковый для всех, не менять):

> Food photo for a restaurant menu: <блюдо>. On a plain off-white ceramic plate, shot from a 45-degree angle, the plate centered and filling most of the frame, on a warm dark walnut wooden table, soft natural window light from the left, shallow depth of field, realistic, appetizing, no text, no hands, no other dishes.

Порядок: сгенерировать → сохранить в raw/<имя>.png → `python3 process.py raw out sheet.jpg` → проверить sheet.jpg →
дописать имя и блюда в assign.py → `python3 build_index.py <repo> out` → PR → выкатка core (рестарт сам поставит фото).

Готово: фото есть у всех 228 позиций меню (169 картинок, одинаковые блюда делят одну).
Партия 29.12 сделана в Gemini по тому же шаблону, по 8 картинок за запрос.

Новое блюдо: сгенерировать картинку по шаблону, положить в raw/, прогнать process.py,
дописать имя и ключи «Категория|Блюдо» в assign.py, затем build_index.py.
