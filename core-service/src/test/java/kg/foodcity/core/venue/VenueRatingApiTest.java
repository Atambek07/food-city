package kg.foodcity.core.venue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.hall.HallRepository;
import kg.foodcity.core.table.DiningTableRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Рейтинг точки от order после отзыва (ТЗ §6.10, core.yaml internalSetVenueRating): только с X-Internal-Key. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class VenueRatingApiTest {

    private static final String KEY = "test-only-internal-key";

    @Autowired
    MockMvc mvc;

    @Autowired
    VenueRepository venueRepository;

    @Autowired
    AppUserRepository userRepository;

    @Autowired
    DiningTableRepository tableRepository;

    @Autowired
    HallRepository hallRepository;

    Long venueId;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        tableRepository.deleteAll();
        hallRepository.deleteAll();
        venueRepository.deleteAll();
        Venue venue = new Venue();
        venue.setSlug("kese");
        venue.setNameKg("Кесе");
        venue.setNameRu("Кесе");
        venueId = venueRepository.save(venue).getId();
    }

    @Test
    void orderSetsRating() throws Exception {
        rating(venueId, "{\"ratingAvg\":4.5,\"ratingCount\":2}", KEY).andExpect(status().isNoContent());
        Venue saved = venueRepository.findById(venueId).orElseThrow();
        assertThat(saved.getRatingAvg()).isEqualByComparingTo(new BigDecimal("4.50"));
        assertThat(saved.getRatingCount()).isEqualTo(2);
    }

    @Test
    void validationUnknownVenueAndKey() throws Exception {
        rating(venueId, "{\"ratingAvg\":5.5,\"ratingCount\":1}", KEY).andExpect(status().isBadRequest());
        rating(venueId, "{\"ratingAvg\":4,\"ratingCount\":-1}", KEY).andExpect(status().isBadRequest());
        rating(999999L, "{\"ratingAvg\":4,\"ratingCount\":1}", KEY).andExpect(status().isNotFound());
        rating(venueId, "{\"ratingAvg\":4,\"ratingCount\":1}", "wrong").andExpect(status().isForbidden());
        assertThat(venueRepository.findById(venueId).orElseThrow().getRatingCount()).isZero();
    }

    private ResultActions rating(Long id, String body, String key) throws Exception {
        return mvc.perform(put("/internal/venues/{id}/rating", id).header("X-Internal-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
