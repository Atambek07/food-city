package kg.foodcity.core.dish;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManagerFactory;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUser;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.auth.Role;
import kg.foodcity.core.common.security.JwtService;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Сторож от N+1 (ЛР 4) для списков персонала на демо-данных (3 точки, ~150 блюд, ~100 столов): число SQL на запрос
 * постоянное. Публичное меню сторожит MenuQueryCountTest. Связи в core — по id, списки грузятся пачками; вызов
 * репозитория в цикле по блюдам поднимет счётчик до сотни и уронит тест.
 */
@SpringBootTest(properties = {"app.seed.dir=../seed", "spring.jpa.properties.hibernate.generate_statistics=true"})
@AutoConfigureMockMvc
@ActiveProfiles("demo-seed")
@Import(TestcontainersConfiguration.class)
class StaffListQueryCountTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    EntityManagerFactory emf;

    @Autowired
    JwtService jwtService;

    @Autowired
    AppUserRepository users;

    Statistics statistics;

    @BeforeEach
    void enable() {
        statistics = emf.unwrap(SessionFactory.class).getStatistics();
    }

    @Test
    void staffListsTakeConstantNumberOfQueries() throws Exception {
        String manager = token("+996700999002", Role.VENUE_MANAGER, 1L);
        String admin = token("+996700999001", Role.ADMIN, null);

        assertThat(statements(get("/api/manage/dishes").header("Authorization", manager))).isLessThanOrEqualTo(3);
        assertThat(statements(get("/api/admin/tables").header("Authorization", admin))).isLessThanOrEqualTo(1);
        assertThat(statistics.getEntityLoadCount()).isGreaterThan(50);
        assertThat(statements(get("/api/admin/venues").header("Authorization", admin))).isLessThanOrEqualTo(2);
    }

    private long statements(MockHttpServletRequestBuilder request) throws Exception {
        statistics.clear();
        mvc.perform(request).andExpect(status().isOk());
        return statistics.getPrepareStatementCount();
    }

    private String token(String phone, Role role, Long venueId) {
        AppUser user = users.findByPhone(phone).orElseGet(() -> {
            AppUser created = new AppUser();
            created.setPhone(phone);
            created.setName(role.name());
            created.setPasswordHash("not-used");
            created.setRole(role);
            created.setVenueId(venueId);
            return users.save(created);
        });
        return "Bearer " + jwtService.access(user);
    }
}
