package kg.foodcity.core.banner;

import static kg.foodcity.core.StaffTokens.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import kg.foodcity.core.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * API-тест админки баннеров: HTTP → SecurityConfig → контроллер → сервис → настоящий PostgreSQL → JSON.
 * Время в ответах — по Бишкеку ({@code +06:00}), в каком бы поясе его ни прислали.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class BannerApiTest {

    private static final String URL = "/api/admin/banners";
    private static final String PERIOD_ERROR = "Конец показа должен быть позже начала";
    private static final String URL_ERROR = "Ссылка должна начинаться с http://, https:// или /";

    @Autowired
    MockMvc mvc;

    @Autowired
    BannerRepository bannerRepository;

    @Autowired
    JdbcTemplate jdbc;

    // БД общая для всех тестов: баннеры не оставляем после себя
    @BeforeEach
    @AfterEach
    void cleanUp() {
        bannerRepository.deleteAll();
    }

    @Test
    void adminCrudBanner() throws Exception {
        String created = send(post(URL), admin(), """
                {"title": {"kg": "Жаңы жыл", "ru": "Новый год"}, "imageUrl": "https://example.com/ny.jpg",
                 "link": "/v/kese", "startsAt": "2026-12-25T10:00:00+06:00", "endsAt": "2027-01-02T00:00:00+06:00",
                 "sortOrder": 2}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.title.kg").value("Жаңы жыл"))
                .andExpect(jsonPath("$.title.ru").value("Новый год"))
                .andExpect(jsonPath("$.imageUrl").value("https://example.com/ny.jpg"))
                .andExpect(jsonPath("$.link").value("/v/kese"))
                .andExpect(jsonPath("$.startsAt").value("2026-12-25T10:00:00+06:00"))
                .andExpect(jsonPath("$.endsAt").value("2027-01-02T00:00:00+06:00"))
                .andExpect(jsonPath("$.sortOrder").value(2))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();

        mvc.perform(get(URL + "/" + id).with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title.ru").value("Новый год"));

        send(put(URL + "/" + id), admin(), """
                {"title": {"kg": "Нооруз", "ru": "Нооруз"}, "imageUrl": "https://example.com/nooruz.jpg",
                 "startsAt": "2027-03-20T00:00:00+06:00", "endsAt": "2027-03-23T00:00:00+06:00"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.title.ru").value("Нооруз"))
                .andExpect(jsonPath("$.link").value(nullValue()))
                .andExpect(jsonPath("$.startsAt").value("2027-03-20T00:00:00+06:00"))
                .andExpect(jsonPath("$.sortOrder").value(0));

        mvc.perform(get(URL).with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].imageUrl").value("https://example.com/nooruz.jpg"));

        mvc.perform(delete(URL + "/" + id).with(admin())).andExpect(status().isNoContent());
        mvc.perform(get(URL + "/" + id).with(admin())).andExpect(status().isNotFound());
        assertThat(bannerRepository.count()).isZero();
    }

    @Test
    void timeIsReturnedInBishkekWhateverOffsetWasSent() throws Exception {
        // 04:00 UTC = 10:00 по Бишкеку; 18:00 UTC 31 декабря = полночь 1 января по Бишкеку
        send(post(URL), admin(), banner("\"startsAt\": \"2026-12-25T04:00:00Z\", \"endsAt\": \"2026-12-31T18:00:00Z\""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.startsAt").value("2026-12-25T10:00:00+06:00"))
                .andExpect(jsonPath("$.endsAt").value("2027-01-01T00:00:00+06:00"));
    }

    @Test
    void bannerWithoutPeriodLinkAndOrderGetsDefaults() throws Exception {
        send(post(URL), admin(), banner(null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.link").value(nullValue()))
                .andExpect(jsonPath("$.startsAt").value(nullValue()))
                .andExpect(jsonPath("$.endsAt").value(nullValue()))
                .andExpect(jsonPath("$.sortOrder").value(0));
    }

    @Test
    void adminListHasAllBannersIncludingInactiveBySortOrderThenId() throws Exception {
        long past = create("\"sortOrder\": 2, \"startsAt\": \"2020-01-01T00:00:00+06:00\","
                + " \"endsAt\": \"2020-02-01T00:00:00+06:00\"");
        long future = create("\"sortOrder\": 0, \"startsAt\": \"2099-01-01T00:00:00+06:00\"");
        long always = create("\"sortOrder\": 1");
        long alwaysToo = create("\"sortOrder\": 1");

        String body = mvc.perform(get(URL).with(admin()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Number> ids = JsonPath.read(body, "$[*].id");
        assertThat(ids).extracting(Number::longValue).containsExactly(future, always, alwaysToo, past);
    }

    @Test
    void endNotLaterThanStartIs400OnCreateAndUpdate() throws Exception {
        long id = create(null);
        String[] badPeriods = {
                // конец раньше начала
                "\"startsAt\": \"2026-12-25T10:00:00+06:00\", \"endsAt\": \"2026-12-24T10:00:00+06:00\"",
                // конец равен началу
                "\"startsAt\": \"2026-12-25T10:00:00+06:00\", \"endsAt\": \"2026-12-25T10:00:00+06:00\"",
                // тот же момент, записанный в разных поясах
                "\"startsAt\": \"2026-12-25T10:00:00+06:00\", \"endsAt\": \"2026-12-25T04:00:00Z\""};

        for (String period : badPeriods) {
            for (MockHttpServletRequestBuilder request : List.of(post(URL), put(URL + "/" + id))) {
                send(request, admin(), banner(period))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.type").value("/problems/validation"))
                        .andExpect(jsonPath("$.errors.length()").value(1))
                        .andExpect(jsonPath("$.errors[0].field").value("endsAt"))
                        .andExpect(jsonPath("$.errors[0].message").value(PERIOD_ERROR));
            }
        }
        assertThat(bannerRepository.count()).isEqualTo(1);
        assertThat(bannerRepository.findById(id).orElseThrow().getStartsAt()).isNull();
    }

    @Test
    void onlyOneBoundOfPeriodIsAllowed() throws Exception {
        send(post(URL), admin(), banner("\"startsAt\": \"2026-12-25T10:00:00+06:00\""))
                .andExpect(status().isCreated());
        send(post(URL), admin(), banner("\"endsAt\": \"2026-12-25T10:00:00+06:00\""))
                .andExpect(status().isCreated());
    }

    @Test
    void requiredFieldsAndLimitsAre400WithFieldName() throws Exception {
        expectFieldError("""
                {"imageUrl": "https://example.com/a.jpg"}
                """, "title", "Укажите заголовок");
        expectFieldError("""
                {"title": {"kg": " ", "ru": "Акция"}, "imageUrl": "https://example.com/a.jpg"}
                """, "title.kg", "Заполните текст на кыргызском");
        expectFieldError("""
                {"title": {"kg": "Акция", "ru": "Акция"}}
                """, "imageUrl", "Укажите ссылку на картинку");
        // у пробелов две ошибки сразу (пусто и не http) — порядок не задан, поэтому ищем нужную среди всех
        send(post(URL), admin(), """
                {"title": {"kg": "Акция", "ru": "Акция"}, "imageUrl": "  "}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'imageUrl')].message",
                        hasItem("Укажите ссылку на картинку")));
        expectFieldError(banner("\"link\": \"https://example.com/" + "a".repeat(481) + "\""),
                "link", "Ссылка длиннее 500 символов");
        expectFieldError(banner("\"sortOrder\": -1"), "sortOrder", "Порядок не может быть отрицательным");
        assertThat(bannerRepository.count()).isZero();
    }

    @Test
    void scriptAndDataLinksAre400WithFieldNameOnCreateAndUpdate() throws Exception {
        long id = create("\"link\": \"/promo/ny\"");
        String[] badUrls = {
                "javascript:alert(1)",
                // схема в любом регистре и с пробелом впереди — браузер всё равно выполнит её
                "JavaScript:alert(1)",
                " javascript:alert(1)",
                "data:text/html,<script>alert(1)</script>",
                // #120: браузер открывает их как чужой сайт; строки идут в JSON как есть, поэтому \\ — это один \
                "//evil.example",
                "/\\\\evil.example",
                // \t в JSON — табуляция: браузер её выбрасывает, и получилось бы //evil.example
                "/\\t/evil.example"};

        for (String bad : badUrls) {
            for (String field : List.of("imageUrl", "link")) {
                String body = "imageUrl".equals(field) ? banner(bad, null) : banner("https://example.com/a.jpg", bad);
                for (MockHttpServletRequestBuilder request : List.of(post(URL), put(URL + "/" + id))) {
                    send(request, admin(), body)
                            .andExpect(status().isBadRequest())
                            .andExpect(jsonPath("$.type").value("/problems/validation"))
                            .andExpect(jsonPath("$.errors.length()").value(1))
                            .andExpect(jsonPath("$.errors[0].field").value(field))
                            .andExpect(jsonPath("$.errors[0].message").value(URL_ERROR));
                }
            }
        }
        assertThat(bannerRepository.count()).isEqualTo(1);
        Banner saved = bannerRepository.findById(id).orElseThrow();
        assertThat(saved.getImageUrl()).isEqualTo("https://example.com/a.jpg");
        assertThat(saved.getLink()).isEqualTo("/promo/ny");
    }

    // текст ошибки — в константе URL_MESSAGE, а ErrorTextsCoverageTest ищет только литералы: перевод проверяем здесь
    @Test
    void linkErrorIsInKyrgyzForKgRequest() throws Exception {
        send(post(URL).header("Accept-Language", "kg"), admin(), banner("https://example.com/a.jpg", "//evil.example"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("link"))
                .andExpect(jsonPath("$.errors[0].message").value("Шилтеме http://, https:// же / менен башталышы керек"));
    }

    @Test
    void httpHttpsAndSitePathsPassAndLinkMayBeNull() throws Exception {
        long id = create(null);
        assertThat(bannerRepository.findById(id).orElseThrow().getLink()).isNull();
        String[][] goodUrls = {
                {"https://example.com/a.jpg", "https://example.com/promo"},
                {"http://example.com/a.jpg", "http://example.com/promo"},
                {"/files/banners/ny.jpg", "/promo/ny"},
                {"/files/banners/ny.jpg", "/v/kese"}};

        for (String[] urls : goodUrls) {
            send(post(URL), admin(), banner(urls[0], urls[1]))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.imageUrl").value(urls[0]))
                    .andExpect(jsonPath("$.link").value(urls[1]));
            send(put(URL + "/" + id), admin(), banner(urls[0], urls[1]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.imageUrl").value(urls[0]))
                    .andExpect(jsonPath("$.link").value(urls[1]));
        }
        // PUT без link убирает ссылку: null проходит и при изменении
        send(put(URL + "/" + id), admin(), banner(null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.link").value(nullValue()));
    }

    @Test
    void timeWithoutOffsetIs400() throws Exception {
        send(post(URL), admin(), banner("\"startsAt\": \"2026-12-25T10:00:00\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"));
    }

    @Test
    void notAdminIs403AndNoTokenIs401() throws Exception {
        long id = create(null);
        for (String role : List.of("CUSTOMER", "COOK", "VENUE_MANAGER", "WAITER", "CASHIER")) {
            RequestPostProcessor token = staff(role, "VENUE_MANAGER".equals(role) || "COOK".equals(role) ? 1L : null);
            mvc.perform(get(URL).with(token)).andExpect(status().isForbidden());
            mvc.perform(get(URL + "/" + id).with(token)).andExpect(status().isForbidden());
            send(post(URL), token, banner(null)).andExpect(status().isForbidden());
            send(put(URL + "/" + id), token, banner(null)).andExpect(status().isForbidden());
            mvc.perform(delete(URL + "/" + id).with(token)).andExpect(status().isForbidden());
        }
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(banner(null)))
                .andExpect(status().isUnauthorized());
        assertThat(bannerRepository.count()).isEqualTo(1);
    }

    @Test
    void missingBannerIs404() throws Exception {
        mvc.perform(get(URL + "/999999").with(admin()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"))
                .andExpect(jsonPath("$.detail").value("Баннер с id 999999 не найден"));
        send(put(URL + "/999999"), admin(), banner(null)).andExpect(status().isNotFound());
        mvc.perform(delete(URL + "/999999").with(admin())).andExpect(status().isNotFound());
    }

    @Test
    void databaseRejectsPeriodWithEndNotAfterStart() {
        // вторая линия защиты: даже мимо API таблица не примет такой период
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO banner (title_kg, title_ru, image_url, starts_at, ends_at)
                VALUES ('a', 'a', 'https://example.com/a.jpg', '2026-12-25 10:00+06', '2026-12-25 10:00+06')
                """))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("banner_period_ck");
    }

    @Test
    void operationIdsMatchContract() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/admin/banners'].get.operationId").value("adminListBanners"))
                .andExpect(jsonPath("$.paths['/api/admin/banners'].post.operationId").value("adminCreateBanner"))
                .andExpect(jsonPath("$.paths['/api/admin/banners/{id}'].get.operationId").value("adminGetBanner"))
                .andExpect(jsonPath("$.paths['/api/admin/banners/{id}'].put.operationId").value("adminUpdateBanner"))
                .andExpect(jsonPath("$.paths['/api/admin/banners/{id}'].delete.operationId")
                        .value("adminDeleteBanner"));
    }

    private void expectFieldError(String body, String field, String message) throws Exception {
        send(post(URL), admin(), body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"))
                .andExpect(jsonPath("$.errors[0].field").value(field))
                .andExpect(jsonPath("$.errors[0].message").value(message));
    }

    /** Создаёт баннер через API и возвращает его id; {@code extra} — дополнительные поля JSON. */
    private long create(String extra) throws Exception {
        String body = send(post(URL), admin(), banner(extra))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    /** Баннер с заданными ссылками; {@code link == null} — поля link в JSON нет. */
    private static String banner(String imageUrl, String link) {
        return "{\"title\": {\"kg\": \"Акция\", \"ru\": \"Акция\"}, \"imageUrl\": \"" + imageUrl + "\""
                + (link == null ? "" : ", \"link\": \"" + link + "\"") + "}";
    }

    /** Минимальный корректный баннер плюс {@code extra} — дополнительные поля JSON (или null). */
    private static String banner(String extra) {
        return "{\"title\": {\"kg\": \"Акция\", \"ru\": \"Акция\"}, \"imageUrl\": \"https://example.com/a.jpg\""
                + (extra == null ? "" : ", " + extra) + "}";
    }

    private ResultActions send(MockHttpServletRequestBuilder request, RequestPostProcessor token, String body)
            throws Exception {
        return mvc.perform(request.with(token).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static RequestPostProcessor admin() {
        return staff("ADMIN", null);
    }
}
