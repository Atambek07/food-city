package kg.foodcity.core.venue;

import static kg.foodcity.core.StaffTokens.manager;
import static kg.foodcity.core.StaffTokens.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * API-тест часов работы: HTTP → контроллер → Bean Validation → сервис → настоящий PostgreSQL → JSON.
 * Две точки — KESE и Tez Tez; менеджер Tez Tez меняет только свою, админ — любую (решение Атамбека по BK-08).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class VenueHoursApiTest {

    private static final String MANAGE = "/api/manage/venues/{id}/hours";
    private static final String ADMIN = "/api/admin/venues/{id}/hours";

    /** Tez Tez из ТЗ: каждый день 10:00 – до полуночи. */
    private static final String TEZ_TEZ_WEEK = week("10:00", "24:00");

    @Autowired
    MockMvc mvc;

    @Autowired
    VenueRepository venueRepository;

    @Autowired
    VenueHoursRepository hoursRepository;

    @Autowired
    AppUserRepository userRepository;

    Long kese;
    Long tezTez;

    @BeforeEach
    void setUp() {
        // сотрудники других тестов ссылаются на точки; часы удаляются вместе с точкой (ON DELETE CASCADE)
        userRepository.deleteAll();
        venueRepository.deleteAll();
        kese = saveVenue("kese");
        tezTez = saveVenue("tez-tez");
    }

    @Test
    void managerSetsOwnWeekAndGetsItBackSortedWithMidnightAs2400() throws Exception {
        send(MANAGE, tezTez, manager(tezTez), """
                [{"dayOfWeek": 7, "openTime": "10:00", "closeTime": "24:00"},
                 {"dayOfWeek": 1, "openTime": "09:30", "closeTime": "22:00"}]
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].dayOfWeek").value(1))
                .andExpect(jsonPath("$[0].openTime").value("09:30"))
                .andExpect(jsonPath("$[0].closeTime").value("22:00"))
                .andExpect(jsonPath("$[1].dayOfWeek").value(7))
                .andExpect(jsonPath("$[1].closeTime").value("24:00"));

        // в БД — именно эти два дня, и 24:00 прочиталось обратно как «24:00»
        assertThat(hoursRepository.findByVenueIdOrderByDayOfWeekAsc(tezTez))
                .extracting(VenueHours::getDayOfWeek, VenueHours::getCloseTime)
                .containsExactly(tuple((short) 1, "22:00"),
                        tuple((short) 7, "24:00"));
    }

    @Test
    void putReplacesWholeWeek() throws Exception {
        send(MANAGE, tezTez, manager(tezTez), TEZ_TEZ_WEEK).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(7)));

        send(MANAGE, tezTez, manager(tezTez), """
                [{"dayOfWeek": 5, "openTime": "12:00", "closeTime": "18:00"}]
                """).andExpect(status().isOk());

        assertThat(hoursRepository.findByVenueIdOrderByDayOfWeekAsc(tezTez))
                .singleElement().extracting(VenueHours::getDayOfWeek).isEqualTo((short) 5);
    }

    @Test
    void emptyArrayClosesVenueForWholeWeek() throws Exception {
        send(MANAGE, tezTez, manager(tezTez), TEZ_TEZ_WEEK).andExpect(status().isOk());

        send(MANAGE, tezTez, manager(tezTez), "[]")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        assertThat(hoursRepository.findByVenueIdOrderByDayOfWeekAsc(tezTez)).isEmpty();
    }

    @Test
    void managerOfOtherVenueIs403AndChangesNothing() throws Exception {
        send(ADMIN, kese, staff("ADMIN", null), week("00:00", "24:00")).andExpect(status().isOk());

        send(MANAGE, kese, manager(tezTez), TEZ_TEZ_WEEK)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("/problems/forbidden"));

        assertThat(hoursRepository.findByVenueIdOrderByDayOfWeekAsc(kese))
                .allSatisfy(day -> assertThat(day.getOpenTime()).isEqualTo("00:00"));
    }

    @Test
    void adminSetsHoursOfAnyVenue() throws Exception {
        send(ADMIN, kese, staff("ADMIN", null), week("00:00", "24:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(7)))
                .andExpect(jsonPath("$[6].closeTime").value("24:00"));
        send(ADMIN, tezTez, staff("ADMIN", null), TEZ_TEZ_WEEK).andExpect(status().isOk());

        assertThat(hoursRepository.findByVenueIdOrderByDayOfWeekAsc(kese)).hasSize(7);
        assertThat(hoursRepository.findByVenueIdOrderByDayOfWeekAsc(tezTez)).hasSize(7);
    }

    @Test
    void rolesAndPaths() throws Exception {
        // менеджер — только свой путь /manage, админ — только /admin; остальные роли — нигде
        send(ADMIN, tezTez, manager(tezTez), TEZ_TEZ_WEEK).andExpect(status().isForbidden());
        send(MANAGE, tezTez, staff("ADMIN", null), TEZ_TEZ_WEEK).andExpect(status().isForbidden());
        for (String role : List.of("COOK", "CASHIER", "WAITER", "CUSTOMER")) {
            send(MANAGE, tezTez, staff(role, tezTez), TEZ_TEZ_WEEK).andExpect(status().isForbidden());
            send(ADMIN, tezTez, staff(role, tezTez), TEZ_TEZ_WEEK).andExpect(status().isForbidden());
        }
        assertThat(hoursRepository.findByVenueIdOrderByDayOfWeekAsc(tezTez)).isEmpty();
    }

    @Test
    void withoutTokenIs401() throws Exception {
        send(MANAGE, tezTez, null, TEZ_TEZ_WEEK).andExpect(status().isUnauthorized());
        send(ADMIN, tezTez, null, TEZ_TEZ_WEEK).andExpect(status().isUnauthorized());
    }

    @Test
    void unknownVenueIs404() throws Exception {
        long unknown = tezTez + 1000;

        send(ADMIN, unknown, staff("ADMIN", null), TEZ_TEZ_WEEK)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"));
        send(MANAGE, unknown, manager(tezTez), TEZ_TEZ_WEEK).andExpect(status().isNotFound());
    }

    @Test
    void openingAtMidnight2400Is400() throws Exception {
        expectFieldError("""
                [{"dayOfWeek": 1, "openTime": "24:00", "closeTime": "24:00"}]
                """, "hours[0].openTime", "Время открытия — ЧЧ:ММ от 00:00 до 23:59");
    }

    @Test
    void wrongTimeFormatIs400() throws Exception {
        for (String close : List.of("24:01", "25:00", "9:00", "10:60", "10:00:00", "")) {
            expectFieldError("[{\"dayOfWeek\": 1, \"openTime\": \"08:00\", \"closeTime\": \"" + close + "\"}]",
                    "hours[0].closeTime", "Время закрытия — ЧЧ:ММ от 00:00 до 23:59 или 24:00");
        }
        expectFieldError("""
                [{"dayOfWeek": 1, "openTime": "8:00", "closeTime": "18:00"}]
                """, "hours[0].openTime", "Время открытия — ЧЧ:ММ от 00:00 до 23:59");
    }

    @Test
    void closingNotAfterOpeningIs400() throws Exception {
        for (String close : List.of("10:00", "09:00", "00:00")) {
            expectFieldError("[{\"dayOfWeek\": 1, \"openTime\": \"10:00\", \"closeTime\": \"" + close + "\"}]",
                    "hours[0].closeTime", "Время закрытия должно быть позже открытия (до полуночи — 24:00)");
        }
    }

    @Test
    void repeatedDayIs400() throws Exception {
        expectFieldError("""
                [{"dayOfWeek": 2, "openTime": "08:00", "closeTime": "12:00"},
                 {"dayOfWeek": 2, "openTime": "14:00", "closeTime": "24:00"}]
                """, "hours[1].dayOfWeek", "Этот день недели уже есть в расписании");
    }

    @Test
    void dayOutsideIsoWeekIs400() throws Exception {
        for (int day : new int[] {0, 8}) {
            expectFieldError("[{\"dayOfWeek\": " + day + ", \"openTime\": \"08:00\", \"closeTime\": \"18:00\"}]",
                    "hours[0].dayOfWeek", "День недели — от 1 (понедельник) до 7 (воскресенье)");
        }
    }

    @Test
    void missingFieldsAre400() throws Exception {
        send(MANAGE, tezTez, manager(tezTez), "[{}]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"))
                .andExpect(jsonPath("$.errors", hasSize(3)))
                .andExpect(jsonPath("$.errors[?(@.field == 'setHours.hours[0].dayOfWeek')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'setHours.hours[0].openTime')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'setHours.hours[0].closeTime')]").exists());
        send(MANAGE, tezTez, manager(tezTez), "[null]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("Укажите день"));
        send(MANAGE, tezTez, manager(tezTez), "{\"dayOfWeek\": 1}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"));
    }

    @Test
    void moreThanSevenDaysIs400() throws Exception {
        String eightDays = "[" + IntStream.rangeClosed(1, 8)
                .mapToObj(d -> "{\"dayOfWeek\": " + Math.min(d, 7) + ", \"openTime\": \"08:00\", \"closeTime\": \"18:00\"}")
                .collect(Collectors.joining(",")) + "]";

        send(MANAGE, tezTez, manager(tezTez), eightDays)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'setHours.hours')].message").value("В неделе не больше 7 дней"));
    }

    @Test
    void adminPathValidatesTheSameWay() throws Exception {
        send(ADMIN, kese, staff("ADMIN", null), """
                [{"dayOfWeek": 1, "openTime": "18:00", "closeTime": "10:00"}]
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("setHoursAdmin.hours[0].closeTime"));
    }

    /**
     * Шаг 5 карточки: список для гостя, админка и меню отдают настоящие часы и isOpenNow. Время запуска теста
     * неизвестно, поэтому здесь только случаи, которые от него не зависят: 24/7 открыта всегда, без часов — закрыта
     * всегда, на паузе — закрыта всегда. Переходы в 09:59/10:00 проверяют VenueScheduleTest и VenueServiceTest.
     */
    @Test
    void venueListsAndMenuShowRealHoursAndOpenNow() throws Exception {
        send(MANAGE, kese, manager(kese), week("00:00", "24:00")).andExpect(status().isOk());

        for (String url : List.of("/api/venues", "/api/admin/venues")) {
            mvc.perform(get(url).with(staff("ADMIN", null)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[?(@.slug == 'kese')].isOpenNow").value(true))
                    .andExpect(jsonPath("$[?(@.slug == 'kese')].hours[6].dayOfWeek").value(7))
                    .andExpect(jsonPath("$[?(@.slug == 'kese')].hours[6].closeTime").value("24:00"))
                    .andExpect(jsonPath("$[?(@.slug == 'tez-tez')].isOpenNow").value(false))
                    .andExpect(jsonPath("$[?(@.slug == 'tez-tez')].hours[*]", hasSize(0)));
        }
        mvc.perform(get("/api/venues/kese/menu"))
                .andExpect(jsonPath("$.venue.isOpenNow").value(true))
                .andExpect(jsonPath("$.venue.hours", hasSize(7)));

        Venue paused = venueRepository.findById(kese).orElseThrow();
        paused.setPaused(true);
        venueRepository.save(paused);

        mvc.perform(get("/api/admin/venues/{id}", kese).with(staff("ADMIN", null)))
                .andExpect(jsonPath("$.isPaused").value(true))
                .andExpect(jsonPath("$.isOpenNow").value(false))
                .andExpect(jsonPath("$.hours", hasSize(7)));
        mvc.perform(get("/api/venues/kese/menu")).andExpect(jsonPath("$.venue.isOpenNow").value(false));
    }

    @Test
    void operationIdsMatchContract() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/manage/venues/{id}/hours'].put.operationId").value("setVenueHours"))
                .andExpect(jsonPath("$.paths['/api/admin/venues/{id}/hours'].put.operationId")
                        .value("setVenueHoursAdmin"));
    }

    /**
     * 400 {@code /problems/validation} с одной ошибкой у поля, а старая неделя не тронута: до ограничений БД
     * (409 или 500) запрос не дошёл. Путь поля начинается с имени метода контроллера — так его пишет Bean Validation.
     */
    private void expectFieldError(String body, String field, String message) throws Exception {
        send(ADMIN, tezTez, staff("ADMIN", null), TEZ_TEZ_WEEK).andExpect(status().isOk());

        send(MANAGE, tezTez, manager(tezTez), body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("setHours." + field))
                .andExpect(jsonPath("$.errors[0].message").value(message));

        assertThat(hoursRepository.findByVenueIdOrderByDayOfWeekAsc(tezTez)).hasSize(7)
                .allSatisfy(day -> assertThat(day.getOpenTime()).isEqualTo("10:00"));
    }

    private ResultActions send(String url, Long venueId, RequestPostProcessor auth, String json) throws Exception {
        var request = put(url, venueId).contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(auth == null ? request : request.with(auth));
    }

    private static String week(String open, String close) {
        return "[" + IntStream.rangeClosed(1, 7)
                .mapToObj(d -> "{\"dayOfWeek\": " + d + ", \"openTime\": \"" + open + "\", \"closeTime\": \"" + close
                        + "\"}")
                .collect(Collectors.joining(",")) + "]";
    }

    private Long saveVenue(String slug) {
        Venue venue = new Venue();
        venue.setSlug(slug);
        venue.setNameKg(slug);
        venue.setNameRu(slug);
        return venueRepository.save(venue).getId();
    }
}
