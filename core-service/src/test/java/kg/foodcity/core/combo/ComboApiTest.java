package kg.foodcity.core.combo;

import static kg.foodcity.core.StaffTokens.manager;
import static kg.foodcity.core.StaffTokens.staff;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalTime;
import kg.foodcity.core.TestClock;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.category.Station;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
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

/**
 * Комбо (AT-14a): CRUD менеджера своей точки → настоящий PostgreSQL → меню гостя (окно времени, стоп-лист, кэш).
 * Сценарий ТЗ С8: Tez Tez — «пицца + напиток» из блюд своей точки.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClock.Config.class})
class ComboApiTest {

    private static final String URL = "/api/manage/combos";

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    VenueRepository venueRepository;
    @Autowired
    CategoryRepository categoryRepository;
    @Autowired
    DishRepository dishRepository;
    @Autowired
    AppUserRepository userRepository;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TestClock clock;

    Long tezTez;
    Long kese;
    Long pepperoni;
    Long margherita;
    Long cola;
    Long plov;

    @BeforeEach
    void setUp() {
        clock.setTime(LocalTime.of(13, 0));
        cleanUp();
        userRepository.deleteAll();
        venueRepository.deleteAll();
        tezTez = saveVenue("tez-tez");
        kese = saveVenue("kese");
        Long pizzas = saveCategory(tezTez, Station.PIZZA);
        pepperoni = saveDish(tezTez, pizzas, "Пепперони");
        margherita = saveDish(tezTez, pizzas, "Маргарита");
        cola = saveDish(tezTez, saveCategory(tezTez, null), "Кола");
        plov = saveDish(kese, saveCategory(kese, Station.HOT), "Плов");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM combo");
        dishRepository.deleteAll();
        categoryRepository.deleteAll();
    }

    @Test
    void managerCreatesComboAndGuestSeesItInTheMenu() throws Exception {
        String created = mvc.perform(post(URL).with(manager(tezTez)).contentType(MediaType.APPLICATION_JSON)
                        .content(combo("12:00", "15:00", pepperoni, margherita, cola)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.venueId").value(tezTez))
                .andExpect(jsonPath("$.name.ru").value("Пицца + напиток"))
                .andExpect(jsonPath("$.price").value("700.00"))
                .andExpect(jsonPath("$.activeFrom").value("12:00"))
                .andExpect(jsonPath("$.slots", hasSize(2)))
                .andExpect(jsonPath("$.slots[0].name.ru").value("Пицца"))
                .andExpect(jsonPath("$.slots[0].dishIds", hasSize(2)))
                .andExpect(jsonPath("$.slots[1].dishIds[0]").value(cola))
                .andReturn().getResponse().getContentAsString();
        long id = json.readTree(created).get("id").asLong();

        mvc.perform(get("/api/venues/tez-tez/menu"))
                .andExpect(jsonPath("$.combos", hasSize(1)))
                .andExpect(jsonPath("$.combos[0].id").value(id))
                .andExpect(jsonPath("$.combos[0].slots[1].dishIds[0]").value(cola));
        mvc.perform(get(URL).with(manager(tezTez))).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get(URL + "/" + id).with(manager(tezTez))).andExpect(jsonPath("$.id").value(id));

        // вне окна (15:00 — конец не входит) комбо в меню нет
        clock.setTime(LocalTime.of(15, 0));
        mvc.perform(get("/api/venues/tez-tez/menu")).andExpect(jsonPath("$.combos", hasSize(0)));

        // кола на стопе → слот «Напиток» пуст → комбо скрыто (кэш сброшен изменением блюда)
        clock.setTime(LocalTime.of(13, 0));
        mvc.perform(patchAvailability(cola, false)).andExpect(status().isOk());
        mvc.perform(get("/api/venues/tez-tez/menu")).andExpect(jsonPath("$.combos", hasSize(0)));
    }

    @Test
    void updateReplacesSlotsAndDeleteRemoves() throws Exception {
        long id = create(combo(null, null, pepperoni, margherita, cola));

        mvc.perform(put(URL + "/" + id).with(manager(tezTez)).contentType(MediaType.APPLICATION_JSON)
                        .content(combo(null, null, margherita, margherita, cola).replace("700.00", "650.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value("650.00"))
                .andExpect(jsonPath("$.slots[0].dishIds", hasSize(1)))
                .andExpect(jsonPath("$.slots[0].dishIds[0]").value(margherita));
        mvc.perform(get("/api/venues/tez-tez/menu")).andExpect(jsonPath("$.combos[0].price").value("650.00"));

        mvc.perform(delete(URL + "/" + id).with(manager(tezTez))).andExpect(status().isNoContent());
        mvc.perform(get(URL + "/" + id).with(manager(tezTez))).andExpect(status().isNotFound());
        mvc.perform(get("/api/venues/tez-tez/menu")).andExpect(jsonPath("$.combos", hasSize(0)));
    }

    @Test
    void onlyOwnVenueDishesAndValidWindow() throws Exception {
        // плов KESE в комбо Tez Tez — 400 (ТЗ С8), несуществующее блюдо — тоже 400
        mvc.perform(post(URL).with(manager(tezTez)).contentType(MediaType.APPLICATION_JSON)
                        .content(combo(null, null, pepperoni, plov, cola)))
                .andExpect(status().isBadRequest());
        mvc.perform(post(URL).with(manager(tezTez)).contentType(MediaType.APPLICATION_JSON)
                        .content(combo(null, null, pepperoni, 999999L, cola)))
                .andExpect(status().isBadRequest());
        mvc.perform(post(URL).with(manager(tezTez)).contentType(MediaType.APPLICATION_JSON)
                        .content(combo("12:00", "12:00", pepperoni, margherita, cola)))
                .andExpect(status().isBadRequest());
        mvc.perform(post(URL).with(manager(tezTez)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":{\"kg\":\"a\",\"ru\":\"a\"},\"price\":\"0\",\"slots\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(2)));
        assertNoCombos();
    }

    @Test
    void otherVenueManagerAndOtherRolesAreForbidden() throws Exception {
        long id = create(combo(null, null, pepperoni, margherita, cola));

        mvc.perform(get(URL + "/" + id).with(manager(kese))).andExpect(status().isForbidden());
        mvc.perform(delete(URL + "/" + id).with(manager(kese))).andExpect(status().isForbidden());
        mvc.perform(get(URL).with(manager(kese))).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get(URL).with(staff("COOK", tezTez))).andExpect(status().isForbidden());
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mvc.perform(get(URL + "/999999").with(manager(tezTez))).andExpect(status().isNotFound());
    }

    private void assertNoCombos() throws Exception {
        mvc.perform(get(URL).with(manager(tezTez))).andExpect(jsonPath("$", hasSize(0)));
    }

    private long create(String body) throws Exception {
        String created = mvc.perform(post(URL).with(manager(tezTez)).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(created).get("id").asLong();
    }

    private org.springframework.test.web.servlet.RequestBuilder patchAvailability(Long dishId, boolean available) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .patch("/api/manage/dishes/" + dishId + "/availability").with(manager(tezTez))
                .contentType(MediaType.APPLICATION_JSON).content("{\"available\":" + available + "}");
    }

    private static String combo(String from, String to, Long pizza1, Long pizza2, Long drink) {
        return """
                {"name":{"kg":"Пицца + суусундук","ru":"Пицца + напиток"},"price":"700.00",
                 "activeFrom":%s,"activeTo":%s,
                 "slots":[{"name":{"kg":"Пицца","ru":"Пицца"},"sortOrder":0,"dishIds":[%d,%d]},
                          {"name":{"kg":"Суусундук","ru":"Напиток"},"sortOrder":1,"dishIds":[%d]}]}"""
                .formatted(from == null ? "null" : "\"" + from + "\"", to == null ? "null" : "\"" + to + "\"",
                        pizza1, pizza2, drink);
    }

    private Long saveVenue(String slug) {
        Venue venue = new Venue();
        venue.setSlug(slug);
        venue.setNameKg(slug);
        venue.setNameRu(slug);
        return venueRepository.save(venue).getId();
    }

    private Long saveCategory(Long venueId, Station station) {
        Category category = new Category();
        category.setVenueId(venueId);
        category.setNameKg("Категория");
        category.setNameRu("Категория");
        category.setStation(station);
        return categoryRepository.save(category).getId();
    }

    private Long saveDish(Long venueId, Long categoryId, String name) {
        Dish dish = new Dish();
        dish.setVenueId(venueId);
        dish.setCategoryId(categoryId);
        dish.setNameKg(name);
        dish.setNameRu(name);
        dish.setPrice(new BigDecimal("500.00"));
        dish.setPrepMinutes(10);
        dish.setAvailable(true);
        return dishRepository.save(dish).getId();
    }
}
