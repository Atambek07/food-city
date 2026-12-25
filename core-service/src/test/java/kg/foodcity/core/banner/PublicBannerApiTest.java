package kg.foodcity.core.banner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.core.TestClock;
import kg.foodcity.core.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/**
 * API-тест публичного {@code GET /api/banners}: гость без токена видит только баннеры, активные сейчас.
 * «Сейчас» задаёт {@link TestClock} (время Бишкека), поэтому результат не зависит от того, когда запущен тест.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClock.Config.class})
class PublicBannerApiTest {

    private static final String URL = "/api/banners";

    @Autowired
    MockMvc mvc;

    @Autowired
    BannerRepository bannerRepository;

    @Autowired
    TestClock clock;

    // БД общая для всех тестов: баннеры не оставляем после себя
    @BeforeEach
    @AfterEach
    void cleanUp() {
        bannerRepository.deleteAll();
    }

    @Test
    void bannerIsHiddenBeforeStartAndFromEndMoment() throws Exception {
        // акция 25 декабря с 10:00 до 18:00 по Бишкеку
        save("Акция", 0, at("10:00"), at("18:00"));

        expectVisibleAt(LocalTime.of(9, 59, 59), 0);
        expectVisibleAt(LocalTime.of(10, 0), 1);
        expectVisibleAt(LocalTime.of(17, 59, 59), 1);
        expectVisibleAt(LocalTime.of(18, 0), 0);
        clock.set(TestClock.DAY.plusDays(1).atTime(12, 0));
        mvc.perform(get(URL)).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void onlyActiveBannersBySortOrderThenId() throws Exception {
        clock.setTime(LocalTime.of(12, 0));
        save("Прошедшая", 0, at("08:00"), at("11:00"));
        save("Будущая", 0, at("13:00"), null);
        long current = save("Текущая", 2, at("11:00"), at("13:00"));
        long always = save("Всегда", 1, null, null);
        long currentToo = save("Текущая 2", 2, null, at("23:00"));

        String body = mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        List<Number> ids = JsonPath.read(body, "$[*].id");
        assertThat(ids).extracting(Number::longValue).containsExactly(always, current, currentToo);
    }

    @Test
    void guestGetsFullBannerWithTimeInBishkek() throws Exception {
        clock.setTime(LocalTime.of(12, 0));
        // начало записано в UTC: 04:00Z = 10:00 по Бишкеку
        Banner banner = banner("Жаңы жыл", 3, OffsetDateTime.parse("2026-12-25T04:00:00Z"), at("18:00"));
        banner.setTitleRu("Новый год");
        banner.setLink("/v/kese");
        bannerRepository.save(banner);

        mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(banner.getId()))
                .andExpect(jsonPath("$[0].title.kg").value("Жаңы жыл"))
                .andExpect(jsonPath("$[0].title.ru").value("Новый год"))
                .andExpect(jsonPath("$[0].imageUrl").value("https://example.com/banner.jpg"))
                .andExpect(jsonPath("$[0].link").value("/v/kese"))
                .andExpect(jsonPath("$[0].startsAt").value("2026-12-25T10:00:00+06:00"))
                .andExpect(jsonPath("$[0].endsAt").value("2026-12-25T18:00:00+06:00"))
                .andExpect(jsonPath("$[0].sortOrder").value(3));
    }

    @Test
    void noBannersGiveEmptyList() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void operationIdMatchesContract() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/banners'].get.operationId").value("listBanners"));
    }

    private void expectVisibleAt(LocalTime time, int count) throws Exception {
        clock.setTime(time);
        mvc.perform(get(URL)).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(count)));
    }

    private long save(String title, int sortOrder, OffsetDateTime startsAt, OffsetDateTime endsAt) {
        return bannerRepository.save(banner(title, sortOrder, startsAt, endsAt)).getId();
    }

    private static Banner banner(String title, int sortOrder, OffsetDateTime startsAt, OffsetDateTime endsAt) {
        Banner banner = new Banner();
        banner.setTitleKg(title);
        banner.setTitleRu(title);
        banner.setImageUrl("https://example.com/banner.jpg");
        banner.setStartsAt(startsAt);
        banner.setEndsAt(endsAt);
        banner.setSortOrder(sortOrder);
        return banner;
    }

    /** Момент «HH:mm» дня {@link TestClock#DAY} по Бишкеку. */
    private static OffsetDateTime at(String time) {
        return TestClock.DAY.atTime(LocalTime.parse(time)).atZone(TestClock.BISHKEK).toOffsetDateTime();
    }
}
