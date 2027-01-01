package kg.foodcity.core.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import kg.foodcity.core.TestcontainersConfiguration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Матрица «роль — эндпоинт — код» (ЛР 6) по правилам SecurityConfig core. {@code ANON} — без токена (401),
 * чужая роль — 403, своя — «пропущен» (любой код, кроме 401 и 403: 200, 400 без параметров, 404 нет записи).
 * Для «пропущен» только GET, чтобы матрица не меняла данные; запрещённые POST/PATCH до контроллера не доходят.
 * У каждого токена есть {@code venueId=1} и {@code hallId=1}: проверяем роль, а не владение точкой.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RoleMatrixTest {

    @Autowired
    MockMvc mvc;

    @ParameterizedTest(name = "{0} {1} {2} → {3}")
    @CsvSource({
            // гость: меню и точки открыты
            "ANON,          GET,   /api/venues,                  ok",
            "ANON,          GET,   /api/me,                      401",
            "CUSTOMER,      GET,   /api/me,                      ok",
            "WAITER,        GET,   /api/me,                      ok",
            // личное клиента
            "CUSTOMER,      GET,   /api/me/reservations,         ok",
            "WAITER,        GET,   /api/me/reservations,         403",
            "ANON,          GET,   /api/me/reservations,         401",
            // менеджер точки; повару и официанту — нет (стоп-лист повара — отдельное правило PATCH)
            "VENUE_MANAGER, GET,   /api/manage/dishes,           ok",
            "COOK,          GET,   /api/manage/dishes,           403",
            "ADMIN,         GET,   /api/manage/dishes,           403",
            "WAITER,        PATCH, /api/manage/dishes/1/availability, 403",
            // брони у кассы: касса, админ и админ этажа читают; менять админ этажа не может
            "CASHIER,       GET,   /api/cashier/reservations,    ok",
            "ADMIN,         GET,   /api/cashier/reservations,    ok",
            "FLOOR_ADMIN,   GET,   /api/cashier/reservations,    ok",
            "WAITER,        GET,   /api/cashier/reservations,    403",
            "FLOOR_ADMIN,   POST,  /api/cashier/reservations,    403",
            // залы: читают админ и админ этажа; создаёт только админ
            "ADMIN,         GET,   /api/admin/halls,             ok",
            "FLOOR_ADMIN,   GET,   /api/admin/halls,             ok",
            "CASHIER,       GET,   /api/admin/halls,             403",
            "FLOOR_ADMIN,   POST,  /api/admin/halls,             403",
            // пользователи — только админ
            "ADMIN,         GET,   /api/admin/users,             ok",
            "FLOOR_ADMIN,   GET,   /api/admin/users,             403",
            "VENUE_MANAGER, GET,   /api/admin/users,             403",
            "ANON,          GET,   /api/admin/users,             401",
            // официант
            "WAITER,        GET,   /api/waiter/tables,           ok",
            "CASHIER,       GET,   /api/waiter/tables,           403",
            // метрики — только админ (ЛР 9)
            "ADMIN,         GET,   /actuator/metrics,            ok",
            "CASHIER,       GET,   /actuator/metrics,            403",
            "ANON,          GET,   /actuator/metrics,            401",
    })
    void roleGetsExpectedCode(String role, String method, String path, String expected) throws Exception {
        if (expected.equals("ok")) {
            assertThat(method).as("«пропущен» проверяем без изменения данных").isEqualTo("GET");
        }
        MockHttpServletRequestBuilder request = request(HttpMethod.valueOf(method), path)
                .contentType(MediaType.APPLICATION_JSON).content("{}");
        if (!role.equals("ANON")) {
            request.with(jwt().jwt(t -> t.subject("1").claim("role", role).claim("venueId", 1).claim("hallId", 1))
                    .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
        }
        int status = mvc.perform(request).andReturn().getResponse().getStatus();
        if (expected.equals("ok")) {
            assertThat(status).as("роль %s пропущена на %s %s", role, method, path).isNotIn(401, 403);
        } else {
            assertThat(status).isEqualTo(Integer.parseInt(expected));
        }
    }
}
