package kg.foodcity.core.dish;

import static kg.foodcity.core.StaffTokens.manager;
import static kg.foodcity.core.StaffTokens.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.Collections;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.venue.Venue;
import kg.foodcity.core.venue.VenueRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * API-тест блюд: HTTP → контроллер → сервис → настоящий PostgreSQL → JSON. Критерии BK-04: чужая точка → 403,
 * категория другой точки → 400, KG/RU обязательны, цена "350.00", устаревшая version → 409.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DishApiTest {

    private static final String URL = "/api/manage/dishes";

    @Autowired
    MockMvc mvc;

    @Autowired
    DishRepository dishRepository;

    @Autowired
    CategoryRepository categoryRepository;

    @Autowired
    VenueRepository venueRepository;

    @Autowired
    AppUserRepository userRepository;

    @Autowired
    JdbcTemplate jdbc;

    Long kese;
    Long tezTez;
    Long keseHot;
    Long keseCold;
    Long tezTezPizza;

    @BeforeEach
    void setUp() {
        cleanUp();
        userRepository.deleteAll();
        venueRepository.deleteAll();
        kese = saveVenue("kese", "KESE Чайкана");
        tezTez = saveVenue("tez-tez", "Tez Tez Pizza");
        keseHot = saveCategory(kese, "Горячее");
        keseCold = saveCategory(kese, "Холодное");
        tezTezPizza = saveCategory(tezTez, "Пицца");
    }

    // БД общая для всех тестов: категории и блюда не оставляем, иначе чужие тесты не смогут удалить точки
    @AfterEach
    void cleanUp() {
        // комбо ссылаются на блюда и точки (тест удаления блюда из комбо): удаляем первыми
        jdbc.update("DELETE FROM combo");
        dishRepository.deleteAll();
        categoryRepository.deleteAll();
    }

    @Test
    void tabletFieldsRoundTripThroughMenu() throws Exception {
        send(post(URL), manager(kese), """
                {"categoryId": %d, "name": {"kg":"Манты","ru":"Манты"}, "price":"350.00",
                 "prepMinutes":25, "ingredients":{"kg":"Эт","ru":"Мясо"},
                 "allergens":[" мука ", "  ", "яйцо"], "isNew":true, "isRecommended":true}
                """.formatted(keseHot))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ingredients.kg").value("Эт"))
                .andExpect(jsonPath("$.allergens", hasSize(2)))
                .andExpect(jsonPath("$.allergens[0]").value("мука"))
                .andExpect(jsonPath("$.isNew").value(true))
                .andExpect(jsonPath("$.isRecommended").value(true));

        String dish = "$.categories[?(@.id == " + keseHot + ")].dishes[0]";
        mvc.perform(get("/api/venues/kese/menu"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(dish + ".ingredients.ru").value("Мясо"))
                .andExpect(jsonPath(dish + ".allergens[1]").value("яйцо"))
                .andExpect(jsonPath(dish + ".isNew").value(true))
                .andExpect(jsonPath(dish + ".isRecommended").value(true));
    }

    @Test
    void rejectsTooManyOrLongAllergens() throws Exception {
        for (String labels : java.util.List.of("\"" + "а".repeat(41) + "\"",
                String.join(",", Collections.nCopies(21, "\"молоко\"")))) {
            send(post(URL), manager(kese), """
                    {"categoryId": %d, "name":{"kg":"Чай","ru":"Чай"}, "price":"50.00",
                     "prepMinutes":5, "allergens":[%s]}
                    """.formatted(keseHot, labels))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void managerCreatesDishWithAllFieldsAndPriceAsString() throws Exception {
        long id = createdId(send(post(URL), manager(kese), """
                {"categoryId": %d, "name": {"kg": "Манты", "ru": "Манты"},
                 "description": {"kg": "Буу менен", "ru": "На пару"}, "price": "350.00", "weight": "325/30 г",
                 "prepMinutes": 25, "tags": ["spicy", "vegetarian"], "available": false,
                 "availableFrom": "08:00", "availableTo": "12:00"}
                """.formatted(keseHot))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.venueId").value(kese))
                .andExpect(jsonPath("$.categoryId").value(keseHot))
                .andExpect(jsonPath("$.name.ru").value("Манты"))
                .andExpect(jsonPath("$.description.ru").value("На пару"))
                .andExpect(jsonPath("$.imageUrl").value(nullValue()))
                // строкой, с копейками
                .andExpect(jsonPath("$.price").value("350.00"))
                .andExpect(jsonPath("$.weight").value("325/30 г"))
                .andExpect(jsonPath("$.prepMinutes").value(25))
                .andExpect(jsonPath("$.tags", hasSize(2)))
                .andExpect(jsonPath("$.tags[0]").value("spicy"))
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.availableFrom").value("08:00"))
                .andExpect(jsonPath("$.availableTo").value("12:00"))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.modifierGroups", hasSize(0))));

        // в БД numeric(10,2) — ровно два знака
        assertThat(jdbc.queryForObject("select price::text from dish where id = ?", String.class, id))
                .isEqualTo("350.00");
        assertThat(jdbc.queryForObject("select data_type || ':' || numeric_precision || ',' || numeric_scale"
                + " from information_schema.columns where table_name = 'dish' and column_name = 'price'", String.class))
                .isEqualTo("numeric:10,2");

        // после чтения из БД теги и время те же
        mvc.perform(get(URL + "/" + id).with(manager(kese)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags[1]").value("vegetarian"))
                .andExpect(jsonPath("$.availableTo").value("12:00"))
                .andExpect(jsonPath("$.price").value("350.00"));
    }

    @Test
    void defaultsAndPriceWithoutKopecks() throws Exception {
        send(post(URL), manager(kese), dish(keseHot, "350"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.price").value("350.00"))
                .andExpect(jsonPath("$.description").value(nullValue()))
                .andExpect(jsonPath("$.tags", hasSize(0)))
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.availableFrom").value(nullValue()));
        send(post(URL), manager(kese), dish(keseHot, "99.9"))
                .andExpect(jsonPath("$.price").value("99.90"));
    }

    @Test
    void badPriceIs400() throws Exception {
        send(post(URL), manager(kese), dish(keseHot, "350.555"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'price')]").exists());
        send(post(URL), manager(kese), dish(keseHot, "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'price')]").exists());
        assertThat(dishRepository.count()).isZero();
    }

    @Test
    void namesOnBothLanguagesAndRequiredFieldsAre400() throws Exception {
        send(post(URL), manager(kese), """
                {"categoryId": %d, "name": {"kg": "Манты", "ru": " "}, "price": "100", "prepMinutes": 10}
                """.formatted(keseHot))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'name.ru')]").exists());
        // описание необязательно, но если есть — на обоих языках
        send(post(URL), manager(kese), """
                {"categoryId": %d, "name": {"kg": "Манты", "ru": "Манты"}, "description": {"ru": "На пару"},
                 "price": "100", "prepMinutes": 10}
                """.formatted(keseHot))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'description.kg')]").exists());
        send(post(URL), manager(kese), "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'categoryId')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'name')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'price')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'prepMinutes')]").exists());
        send(post(URL), manager(kese), """
                {"categoryId": %d, "name": {"kg": "Манты", "ru": "Манты"}, "price": "100", "prepMinutes": 0}
                """.formatted(keseHot))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'prepMinutes')]").exists());
        assertThat(dishRepository.count()).isZero();
    }

    @Test
    void tooLongTextsAndTooManyTagsAre400() throws Exception {
        send(post(URL), manager(kese), dishWith("\"weight\": \"%s\"".formatted("г".repeat(51))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'weight')]").exists());
        send(post(URL), manager(kese), dishWith("\"tags\": [%s]".formatted(tags(21, "spicy"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'tags')]").exists());
        send(post(URL), manager(kese), dishWith("\"tags\": [\"%s\"]".formatted("a".repeat(51))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'tags[0]')]").exists());
        send(post(URL), manager(kese), dishWith("\"tags\": [\"spicy\", \"\"]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'tags[1]')]").exists());
        send(post(URL), manager(kese), """
                {"categoryId": %d, "name": {"kg": "%s", "ru": "Манты"}, "price": "100", "prepMinutes": 10}
                """.formatted(keseHot, "а".repeat(1001)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'name.kg')]").exists());
        assertThat(dishRepository.count()).isZero();
    }

    @Test
    void textsAndTagsExactlyAtLimitAreAccepted() throws Exception {
        send(post(URL), manager(kese), """
                {"categoryId": %d, "name": {"kg": "%s", "ru": "Манты"}, "price": "100", "prepMinutes": 10,
                 "weight": "%s", "tags": [%s]}
                """.formatted(keseHot, "а".repeat(1000), "г".repeat(50), tags(20, "a".repeat(50))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tags.length()").value(20));
    }

    /**
     * Тег — код латиницей, как в поиске {@code tags=spicy} (решение Атамбека по BK-06). «острое» и «Spicy» → 400
     * с понятным текстом, молча в нижний регистр не переводим. Правило одно для POST и PUT.
     */
    @Test
    void tagMustBeLowercaseLatinCode() throws Exception {
        String formatError = "Тег — латиница в нижнем регистре, цифры и дефис, например spicy";
        for (String badTag : new String[] {"острое", "Spicy", "spicy food", "spicy_hot"}) {
            send(post(URL), manager(kese), dishWith("\"tags\": [\"%s\"]".formatted(badTag)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.length()").value(1))
                    .andExpect(jsonPath("$.errors[0].field").value("tags[0]"))
                    .andExpect(jsonPath("$.errors[0].message").value(formatError));
        }
        assertThat(dishRepository.count()).isZero();

        long id = createdId(send(post(URL), manager(kese),
                dishWith("\"tags\": [\"vegetarian\", \"gluten-free\", \"18-plus\"]"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tags[0]").value("vegetarian"))
                .andExpect(jsonPath("$.tags[2]").value("18-plus")));

        // PUT с русским тегом → 400, в блюде остались старые теги
        send(put(URL + "/" + id), manager(kese), withVersion(dishWith("\"tags\": [\"вегетарианское\"]"), 0))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value(formatError));
        mvc.perform(get(URL + "/" + id).with(manager(kese)))
                .andExpect(jsonPath("$.tags", hasSize(3)))
                .andExpect(jsonPath("$.tags[0]").value("vegetarian"))
                .andExpect(jsonPath("$.version").value(0));
    }

    @Test
    void badTimeFormatIs400() throws Exception {
        send(post(URL), manager(kese), """
                {"categoryId": %d, "name": {"kg": "Каша", "ru": "Каша"}, "price": "100", "prepMinutes": 10,
                 "availableTo": "12 часов"}
                """.formatted(keseHot))
                .andExpect(status().isBadRequest());
    }

    /**
     * BK-07, замечание Атамбека к PR #37: окно 10:00–10:00 — нулевой длины, блюдо с ним не видно никогда, а менеджер
     * ставит такое по ошибке. Форма его не принимает ни в POST, ни в PUT: 400 с ошибкой у поля availableTo, в БД
     * ничего не меняется.
     */
    @Test
    void sameStartAndEndOfWindowIs400OnCreateAndUpdate() throws Exception {
        String sameWindow = "\"availableFrom\": \"10:00\", \"availableTo\": \"10:00\"";
        String message = "Начало и конец окна совпадают";

        send(post(URL), manager(kese), dishWith(sameWindow))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("availableTo"))
                .andExpect(jsonPath("$.errors[0].message").value(message));
        // ошибка окна приходит вместе с другими ошибками формы, а не вместо них
        send(post(URL), manager(kese), """
                {"name": {"kg": "Манты", "ru": "Манты"}, "price": "100", "prepMinutes": 10, %s}
                """.formatted(sameWindow))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[?(@.field == 'categoryId')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'availableTo')]").exists());
        assertThat(dishRepository.count()).isZero();

        long id = createdId(send(post(URL), manager(kese),
                dishWith("\"availableFrom\": \"08:00\", \"availableTo\": \"12:00\""))
                .andExpect(status().isCreated()));

        send(put(URL + "/" + id), manager(kese), withVersion(dishWith(sameWindow), 0))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("availableTo"))
                .andExpect(jsonPath("$.errors[0].message").value(message));
        // в блюде старое окно, version та же
        mvc.perform(get(URL + "/" + id).with(manager(kese)))
                .andExpect(jsonPath("$.availableFrom").value("08:00"))
                .andExpect(jsonPath("$.availableTo").value("12:00"))
                .andExpect(jsonPath("$.version").value(0));
    }

    /** Одна граница и окно через полночь ({@code from > to}) по-прежнему можно — и в POST, и в PUT. */
    @Test
    void oneBoundAndWindowOverMidnightAreAccepted() throws Exception {
        send(post(URL), manager(kese), dishWith("\"availableFrom\": \"18:00\""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.availableFrom").value("18:00"))
                .andExpect(jsonPath("$.availableTo").value(nullValue()));
        send(post(URL), manager(kese), dishWith("\"availableTo\": \"12:00\""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.availableFrom").value(nullValue()))
                .andExpect(jsonPath("$.availableTo").value("12:00"));
        long id = createdId(send(post(URL), manager(kese),
                dishWith("\"availableFrom\": \"22:00\", \"availableTo\": \"02:00\""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.availableFrom").value("22:00"))
                .andExpect(jsonPath("$.availableTo").value("02:00")));

        send(put(URL + "/" + id), manager(kese),
                withVersion(dishWith("\"availableFrom\": \"23:00\", \"availableTo\": \"01:00\""), 0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableFrom").value("23:00"))
                .andExpect(jsonPath("$.availableTo").value("01:00"));
        send(put(URL + "/" + id), manager(kese), withVersion(dishWith("\"availableFrom\": \"18:00\""), 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableFrom").value("18:00"))
                .andExpect(jsonPath("$.availableTo").value(nullValue()))
                .andExpect(jsonPath("$.version").value(2));
    }

    @Test
    void categoryOfOtherVenueIs400() throws Exception {
        send(post(URL), manager(kese), dish(tezTezPizza, "350"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Категория с id " + tezTezPizza + " не найдена в вашей точке"));
        send(post(URL), manager(kese), dish(999999L, "350"))
                .andExpect(status().isBadRequest());
        assertThat(dishRepository.count()).isZero();
    }

    @Test
    void otherVenueManagerCannotReadChangeOrDeleteDish() throws Exception {
        long id = createdId(send(post(URL), manager(kese), dish(keseHot, "350")).andExpect(status().isCreated()));

        mvc.perform(get(URL + "/" + id).with(manager(tezTez)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("/problems/forbidden"));
        send(put(URL + "/" + id), manager(tezTez), withVersion(dish(tezTezPizza, "1"), 0))
                .andExpect(status().isForbidden());
        mvc.perform(delete(URL + "/" + id).with(manager(tezTez)))
                .andExpect(status().isForbidden());
        // чужого блюда нет и в списке
        mvc.perform(get(URL).with(manager(tezTez)))
                .andExpect(jsonPath("$", hasSize(0)));

        assertThat(dishRepository.findById(id)).get().extracting(Dish::getPrice)
                .satisfies(price -> assertThat(price).isEqualByComparingTo("350.00"));
    }

    @Test
    void updateWithCurrentVersionThenStaleVersionIs409() throws Exception {
        long id = createdId(send(post(URL), manager(kese), dish(keseHot, "350")));

        // version 0 — актуальная: меняем цену и категорию, version становится 1
        send(put(URL + "/" + id), manager(kese), withVersion(dish(keseCold, "400.50"), 0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value("400.50"))
                .andExpect(jsonPath("$.categoryId").value(keseCold))
                .andExpect(jsonPath("$.version").value(1));

        // второй менеджер всё ещё с version 0 → 409, его цена не записалась
        send(put(URL + "/" + id), manager(kese), withVersion(dish(keseHot, "1.00"), 0))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/conflict"));

        // с новой version (1) — снова можно
        send(put(URL + "/" + id), manager(kese), withVersion(dish(keseHot, "410"), 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));

        assertThat(jdbc.queryForObject("select price::text from dish where id = ?", String.class, id))
                .isEqualTo("410.00");
    }

    @Test
    void updateWithoutVersionIs400() throws Exception {
        long id = createdId(send(post(URL), manager(kese), dish(keseHot, "350")));

        send(put(URL + "/" + id), manager(kese), dish(keseHot, "400"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Укажите version — её отдаёт GET блюда"));
    }

    @Test
    void updateCannotMoveDishToCategoryOfOtherVenue() throws Exception {
        long id = createdId(send(post(URL), manager(kese), dish(keseHot, "350")));

        send(put(URL + "/" + id), manager(kese), withVersion(dish(tezTezPizza, "350"), 0))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listIncludesUnavailableAndFiltersByCategory() throws Exception {
        send(post(URL), manager(kese), dish(keseHot, "100"));
        send(post(URL), manager(kese), """
                {"categoryId": %d, "name": {"kg": "Окрошка", "ru": "Окрошка"}, "price": "200", "prepMinutes": 5,
                 "available": false}
                """.formatted(keseCold));
        send(post(URL), manager(tezTez), dish(tezTezPizza, "500"));

        mvc.perform(get(URL).with(manager(kese)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
        mvc.perform(get(URL).param("categoryId", keseCold.toString()).with(manager(kese)))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name.ru").value("Окрошка"))
                .andExpect(jsonPath("$[0].available").value(false));
        // категория чужой точки — пусто, а не чужие блюда
        mvc.perform(get(URL).param("categoryId", tezTezPizza.toString()).with(manager(kese)))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void deleteOwnDishAndUnknownIdIs404() throws Exception {
        long id = createdId(send(post(URL), manager(kese), dish(keseHot, "350")));

        mvc.perform(delete(URL + "/" + id).with(manager(kese))).andExpect(status().isNoContent());
        assertThat(dishRepository.existsById(id)).isFalse();

        mvc.perform(get(URL + "/" + id).with(manager(kese)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"));
        send(put(URL + "/" + id), manager(kese), withVersion(dish(keseHot, "1"), 0))
                .andExpect(status().isNotFound());
        mvc.perform(delete(URL + "/" + id).with(manager(kese))).andExpect(status().isNotFound());
    }

    @Test
    void dishInComboIs409AndStaysUntilRemovedFromCombo() throws Exception {
        long shorpo = createdId(send(post(URL), manager(kese), dish(keseHot, "250")));
        Long lunch = jdbc.queryForObject("INSERT INTO combo (venue_id, name_kg, name_ru, price)"
                + " VALUES (?, 'Бизнес-ланч', 'Бизнес-ланч', 450) RETURNING id", Long.class, kese);
        Long soup = jdbc.queryForObject("INSERT INTO combo_slot (combo_id, name_kg, name_ru)"
                + " VALUES (?, 'Шорпо', 'Суп') RETURNING id", Long.class, lunch);
        jdbc.update("INSERT INTO combo_slot_dish (slot_id, dish_id) VALUES (?, ?)", soup, shorpo);

        mvc.perform(delete(URL + "/" + shorpo).with(manager(kese)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/conflict"))
                .andExpect(jsonPath("$.detail").value(
                        "Блюдо входит в комбо «Бизнес-ланч»: сначала уберите его из комбо или выключите блюдо"));
        mvc.perform(delete(URL + "/" + shorpo).with(manager(kese)).header("Accept-Language", "kg"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        "Тамак «Бизнес-ланч» комбосуна кирет: адегенде аны комбодон алыңыз же тамакты өчүрүп коюңуз"));
        // блюдо и слот комбо на месте: база ничего не удалила
        assertThat(dishRepository.existsById(shorpo)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM combo_slot_dish WHERE dish_id = ?", Integer.class,
                shorpo)).isEqualTo(1);

        // убрали из комбо — удаляется, как раньше
        jdbc.update("DELETE FROM combo_slot_dish WHERE dish_id = ?", shorpo);
        mvc.perform(delete(URL + "/" + shorpo).with(manager(kese))).andExpect(status().isNoContent());
        assertThat(dishRepository.existsById(shorpo)).isFalse();
    }

    @Test
    void withoutTokenIs401AndOtherRolesAre403() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        send(post(URL), null, dish(keseHot, "350")).andExpect(status().isUnauthorized());

        mvc.perform(get(URL).with(staff("COOK", kese))).andExpect(status().isForbidden());
        send(post(URL), staff("ADMIN", null), dish(keseHot, "350")).andExpect(status().isForbidden());
        assertThat(dishRepository.count()).isZero();
    }

    private static String dish(Long categoryId, String price) {
        return """
                {"categoryId": %d, "name": {"kg": "Лагман", "ru": "Лагман"}, "price": "%s", "prepMinutes": 20}
                """.formatted(categoryId, price);
    }

    /** Блюдо с ценой 100 и ещё одним полем, например {@code "weight": "300 г"}. */
    private String dishWith(String extraField) {
        return """
                {"categoryId": %d, "name": {"kg": "Манты", "ru": "Манты"}, "price": "100", "prepMinutes": 10, %s}
                """.formatted(keseHot, extraField);
    }

    private static String tags(int count, String tag) {
        return String.join(", ", Collections.nCopies(count, "\"" + tag + "\""));
    }

    private static String withVersion(String json, long version) {
        return json.trim().replaceFirst("}$", ", \"version\": " + version + "}");
    }

    /** Имена операций — как в контракте фронта (frontend/src/api/core.d.ts): по ним фронт зовёт API. */
    @Test
    void operationIdsMatchFrontendContract() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/manage/dishes'].get.operationId").value("listDishes"))
                .andExpect(jsonPath("$.paths['/api/manage/dishes'].post.operationId").value("createDish"))
                .andExpect(jsonPath("$.paths['/api/manage/dishes/{id}'].get.operationId").value("getDish"))
                .andExpect(jsonPath("$.paths['/api/manage/dishes/{id}'].put.operationId").value("updateDish"))
                .andExpect(jsonPath("$.paths['/api/manage/dishes/{id}'].delete.operationId").value("deleteDish"))
                .andExpect(jsonPath("$.paths['/api/manage/dishes/{id}/image'].post.operationId").value("uploadDishImage"));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, RequestPostProcessor auth, String json)
            throws Exception {
        request.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(auth == null ? request : request.with(auth));
    }

    private static long createdId(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }

    private Long saveVenue(String slug, String name) {
        Venue venue = new Venue();
        venue.setSlug(slug);
        venue.setNameKg(name);
        venue.setNameRu(name);
        return venueRepository.save(venue).getId();
    }

    private Long saveCategory(Long venueId, String nameRu) {
        Category category = new Category();
        category.setVenueId(venueId);
        category.setNameKg(nameRu);
        category.setNameRu(nameRu);
        return categoryRepository.save(category).getId();
    }

    @Test
    void priceChangesAndStopListAreRecordedInAuditLog() throws Exception {
        jdbc.execute("TRUNCATE audit_log");
        long id = createdId(send(post(URL), manager(kese), dish(keseHot, "350")));
        send(put(URL + "/" + id), manager(kese), withVersion(dish(keseHot, "390"), 0)).andExpect(status().isOk());
        mvc.perform(patch(URL + "/" + id + "/availability").with(manager(kese))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\": false}"))
                .andExpect(status().isOk());

        // свежие сверху; автор — subject токена менеджера
        mvc.perform(get("/api/admin/audit").param("entity", "dish").param("entityId", String.valueOf(id))
                        .with(staff("ADMIN", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].action").value("DISH_AVAILABILITY"))
                .andExpect(jsonPath("$[0].details.available").value(false))
                .andExpect(jsonPath("$[1].action").value("DISH_UPDATE"))
                .andExpect(jsonPath("$[1].details.oldPrice").value("350.00"))
                .andExpect(jsonPath("$[1].details.price").value("390.00"))
                .andExpect(jsonPath("$[2].action").value("DISH_CREATE"))
                .andExpect(jsonPath("$[2].actorId").isNotEmpty());

        // журнал читает только ADMIN
        mvc.perform(get("/api/admin/audit").with(manager(kese))).andExpect(status().isForbidden());

        // неудачное изменение (чужая версия) в журнал не попадает: запись в той же транзакции
        send(put(URL + "/" + id), manager(kese), withVersion(dish(keseHot, "1"), 0)).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'DISH_UPDATE'", Integer.class))
                .isEqualTo(1);
    }
}
