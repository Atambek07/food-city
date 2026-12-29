# Фото блюд: что осталось сгенерировать

Шаблон стиля (одинаковый для всех, не менять):

> Food photo for a restaurant menu: <блюдо>. On a plain off-white ceramic plate, shot from a 45-degree angle, the plate centered and filling most of the frame, on a warm dark walnut wooden table, soft natural window light from the left, shallow depth of field, realistic, appetizing, no text, no hands, no other dishes.

Порядок: сгенерировать → сохранить в raw/<имя>.png → `python3 process.py raw out sheet.jpg` → проверить sheet.jpg →
дописать имя и блюда в assign.py → `python3 build_index.py <repo> out` → PR → выкатка core (рестарт сам поставит фото).

Осталось: 191 позиций меню.

| Категория · блюдо | Что на фото (англ., вставить вместо <блюдо>) |
|---|---|
| Чаи · Чай черный | black tea cup |
| Чаи · Чай зеленый | green tea cup |
| Чаи · Чай Жасмин | jasmine tea |
| Чаи · Чай Ассам | black tea cup |
| Чаи · Чай Молочный Улун | oolong tea |
| Чаи · Чай Сенча | green tea cup |
| Чаи · Чай Эрл грей | black tea cup |
| Чаи · Черный с чабрецом | herbal tea thyme |
| Чаи · Таруу чай | tea with milk |
| Чаи · Апамдын чайы | tea with milk |
| Чаи · Цитрусовый | lemon tea teapot |
| Чаи · Облепиха-апельсин | sea buckthorn tea |
| Чаи · Полезный | herbal tea teapot |
| Чаи · Малина-имбирь | raspberry tea |
| Чаи · Имбирный | ginger tea lemon |
| Чаи · Пряный | spiced tea cinnamon |
| Чаи · Ягодный | berry tea teapot |
| Чаи · Курага-корица | spiced tea cinnamon |
| Чаи · Карак чай | masala chai |
| Чаи · Масала чай | masala chai |
| Чаи · Чай Ташкентский | lemon tea teapot |
| Напитки · Компот | compote drink glass |
| Напитки · Соки в ассортименте | fruit juice glasses |
| Напитки · Вода без газа / газированная | glass of water |
| Напитки · Жалал-Абад вода | glass of water |
| Напитки · Coca-Cola, Sprite, Fanta | cola glass ice |
| Напитки · Coca-Cola Zero | cola glass ice |
| Напитки · Coca-Cola Zero, Fanta | cola glass ice |
| Напитки · Milaf Cola | cola glass ice |
| Напитки · Kinza (в ассортименте) | soda glass ice |
| Напитки · Лимонад AVA | lemonade glass |
| Напитки · Чалап | ayran drink |
| Лимонады · Мохито классический | mojito |
| Лимонады · Мохито клубничный | strawberry mojito |
| Лимонады · Манго-маракуйя | mango passion fruit drink |
| Лимонады · Ягодный | berry lemonade |
| Лимонады · Вишня-гранат | pomegranate lemonade |
| Лимонады · Ананас-лайм | pineapple lemonade |
| Лимонады · Тропический | tropical cocktail drink |
| Лимонады · Цитрус | citrus lemonade |
| Айс-ти · Черный | iced tea lemon |
| Айс-ти · Зеленый | iced green tea |
| Айс-ти · Облепиха | sea buckthorn drink |
| Айс-ти · Смородина | currant iced tea |
| Смузи · Апельсиновый | orange smoothie |
| Смузи · Вишнёвый | cherry smoothie |
| Смузи · Зелёный детокс | green smoothie |
| Кофе · Эспрессо | espresso cup |
| Кофе · Американо | americano coffee cup |
| Кофе · Капучино | cappuccino cup |
| Кофе · Капучино Мега | cappuccino cup |
| Кофе · Латте | latte glass |
| Кофе · Раф | latte glass |
| Айс кофе · Айс Американо | iced coffee |
| Айс кофе · Айс Капучино | iced coffee |
| Айс кофе · Айс Латте | iced latte |
| Айс кофе · Бамбл Гранат | espresso tonic |
| Айс кофе · Бамбл Апельсин | bumble coffee orange juice |
| Айс кофе · Эспрессо тоник | espresso tonic |
| Фреши · Апельсиновый | orange juice glass |
| Фреши · Морковный | carrot juice |
| Фреши · Яблочный | apple juice glass |
| Милкшейки · Классический | vanilla milkshake |
| Милкшейки · Клубничный | strawberry milkshake |
| Милкшейки · С шоколадом | chocolate milkshake |
| Мороженое · В ассортименте | ice cream scoops bowl |
| Мороженое · С фруктами | ice cream with fruits |
| Завтраки · Блины со сгущенкой | crepes condensed milk |
| Завтраки · Блины со сметаной | pancakes sour cream |
| Завтраки · Блины с нутеллой | crepes chocolate |
| Завтраки · Блины с творогом | crepes cottage cheese |
| Завтраки · Сырники | syrniki |
| Завтраки · Яичница-глазунья | fried eggs pan |
| Завтраки · Омлет с овощами | omelette vegetables |
| Завтраки · Шакшука | shakshuka |
| Завтраки · Яичница с сосисками | fried eggs sausages |
| Завтраки · Деревенский завтрак | breakfast potatoes eggs |
| Завтраки · Английский завтрак | english breakfast |
| Завтраки · Каши | oatmeal porridge bowl |
| Салаты · Морковча | korean carrot salad |
| Салаты · Витаминка капустная | cabbage salad |
| Салаты · Витаминка свекольная | beet salad |
| Салаты · Капустный | cabbage salad |
| Салаты · Свежий салат | fresh vegetable salad tomato cucumber |
| Салаты · Винегрет | vinaigrette beet salad |
| Салаты · Огурцы с чесноком | cucumber salad garlic |
| Салаты · Оливье | olivier salad |
| Салаты · Грибы со сметаной | mushrooms sour cream |
| Салаты · Гурман | meat salad |
| Салаты · Нежный салат с курицей | chicken salad |
| Салаты · Свекольный с творожным сыром | beet salad cheese |
| Салаты · Брокколи | broccoli salad |
| Салаты · Фунчоза с мясом | funchoza noodles |
| Салаты · Эноки в сладко-остром соусе | enoki mushrooms |
| Салаты · Стеклянная фунчоза | glass noodles salad |
| Салаты · Хрустящие баклажаны | crispy eggplant |
| Салаты · Восточный салат | meat salad |
| Салаты · Греческий | greek salad |
| Салаты · Цезарь с курицей | caesar salad |
| Вторые блюда · Соленья в томате | pickled vegetables |
| Вторые блюда · Вок · Жареная чучвара | fried dumplings |
| Вторые блюда · Вок · Босо лагман | fried noodles meat |
| Вторые блюда · Вок · Курица с фри | chicken french fries |
| Вторые блюда · Вок · Мушуру | stir fry meat vegetables |
| Вторые блюда · Вок · Телятина с фри | beef french fries |
| Вторые блюда · Вок · Курица в кисло-сладком соусе | sweet and sour chicken |
| Вторые блюда · Вок · Телятина жареная с овощами и гарниром рис | beef stir fry rice |
| Вторые блюда · Европа · Вареники с картошкой | vareniki |
| Вторые блюда · Европа · Тефтели на пару с пюре | meatballs mashed potatoes |
| Вторые блюда · Европа · Куриный шницель | chicken schnitzel |
| Вторые блюда · Европа · Бифштекс с яйцом и пюре | steak with egg |
| Вторые блюда · Европа · Фрикасе с рисом | chicken fricassee rice |
| Вторые блюда · Европа · Голубцы | cabbage rolls |
| Вторые блюда · Европа · Котлеты куриные с пюре | cutlets mashed potatoes |
| Вторые блюда · Европа · Куриная голень с пюре | chicken drumsticks |
| Вторые блюда · Европа · Котлеты по-домашнему с пюре | cutlets mashed potatoes |
| Вторые блюда · Европа · Бризоль с гарниром пюре | meat chop mashed potatoes |
| Вторые блюда · Европа · Бефстроганов с гарниром пюре | beef stroganoff |
| Вторые блюда · Европа · Гуляш с гарниром пюре | goulash mashed potatoes |
| Манты и оромо · Дрожжевые манты с мясом и картошкой | steamed buns |
| Манты и оромо · Жареные дрожжевые манты с мясом и картошкой | fried pies |
| Манты и оромо · Суу-манты с мясом | dumplings soup |
| Супы · Суп-лапша | chicken noodle soup |
| Супы · Чечевичный | lentil soup |
| Супы · Окрошка | okroshka |
| Супы · Борщ | borscht |
| Супы · Суп с фрикадельками | meatball soup |
| Супы · Солянка | solyanka |
| Супы · Рамен | ramen |
| Шаурма и гамбургеры · Гамбургер с курицей | chicken burger |
| Шаурма и гамбургеры · Гамбургер с говядиной | beef burger |
| Шаурма и гамбургеры · Шаурма с курицей | shawarma |
| Шаурма и гамбургеры · Шаурма с говядиной | shawarma |
| Шаурма и гамбургеры · Запеченная шаурма с курицей | shawarma |
| Шаурма и гамбургеры · Запеченная шаурма с говядиной | shawarma |
| Хлебные изделия · Каймак | clotted cream bowl |
| Гарниры · Рис | boiled rice bowl |
| Гарниры · Гречка | buckwheat |
| Гарниры · Пюре | mashed potatoes |
| Гарниры · Фри | french fries |
| Гарниры · Картофель кантри | potato wedges |
| Гарниры · Жареный рис | fried rice |
| Десерты · Пахлава | baklava |
| Десерты · Медовик | honey cake |
| Десерты · Чак-чак со сгущенкой | chak chak |
| Десерты · Прага | chocolate cake |
| Десерты · Восточный Наполеон | napoleon cake |
| Десерты · Наполеон с малиной | napoleon cake |
| Десерты · Чизкейк | cheesecake |
| Пицца · Сырная | cheese pizza |
| Пицца · Пепперони | pepperoni pizza |
| Пицца · Двойная Пепперони | pepperoni pizza |
| Пицца · Маргарита | margherita pizza |
| Пицца · Цезарь с курицей | chicken caesar pizza |
| Пицца · Чикен Бум | chicken pizza |
| Пицца · Мясная | meat pizza |
| Пицца · С курицей и картошкой пай | chicken pizza |
| Пицца · Азиатская | chicken pizza |
| Пицца · Цыпленок ранчо | chicken pizza |
| Пицца · Двойной цыпленок | chicken pizza |
| Пицца · Цыпленок BBQ | bbq chicken pizza |
| Пицца · Охотничья | sausage pizza |
| Фастфуд · Крылышки жареные | fried chicken wings |
| Фастфуд · Бургер с куриной котлетой | chicken burger |
| Фастфуд · Бургер с говядиной | beef burger |
| Фастфуд · Наггетсы | chicken nuggets |
| Фастфуд · Фри | french fries |
| Фастфуд · Картофель кантри | potato wedges |
| Фастфуд · Фудстер с курицей | pizza roll |
| Фастфуд · Фудстер с мясом | pizza roll |
| Фастфуд · Фудстер Пепперони | pizza roll |
| Салаты · Свекольный с орехами | beet salad walnuts |
| Салаты · Гнездо | chicken salad |
| Салаты · Салат с грудкой и апельсинами | chicken orange salad |
| Салаты · Весенний | fresh vegetable salad tomato cucumber |
| Супы · Грибной | mushroom soup |
| Вторые блюда · Бефстроганов с пюре | beef stroganoff |
| Вторые блюда · Фрикасе с рисом | chicken fricassee rice |
| Вторые блюда · Котлеты куриные с пюре | cutlets mashed potatoes |
| Вторые блюда · Котлеты по-домашнему | cutlets mashed potatoes |
| Вторые блюда · Тефтели с пюре | meatballs mashed potatoes |
| Вторые блюда · Фрикадельки в белом соусе | meatballs cream sauce |
| Вторые блюда · Спагетти с фрикадельками | spaghetti meatballs |
| Вторые блюда · Болоньезе | spaghetti bolognese |
| Вторые блюда · Пенне в сырном соусе | penne cheese sauce |
| Вторые блюда · Феттучини с курицей | fettuccine chicken |
| Вторые блюда · Куриная грудка с брокколи и гречкой | chicken breast broccoli |
| Вторые блюда · Куриный шницель | chicken schnitzel |
| Вторые блюда · Рыба на подушке из пюре под сливочным соусом | fish mashed potatoes |
| Вторые блюда · Вареники с картошкой | vareniki |
| Выпечка · Хлебная корзина | bread basket |
