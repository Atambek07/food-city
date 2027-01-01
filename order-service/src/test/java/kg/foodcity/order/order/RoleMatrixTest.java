package kg.foodcity.order.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import java.util.Map;
import kg.foodcity.order.TestJwt;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Матрица «роль — эндпоинт — код» (ЛР 6) по правилам SecurityConfig order и {@code @PreAuthorize}. Токены настоящие
 * (подписанные, {@link TestJwt}): проверяется весь путь от заголовка до правила. {@code ANON} — без токена (401),
 * чужая роль — 403, своя — «пропущен» (любой код, кроме 401 и 403). «Пропущен» — только GET, чтобы не менять данные.
 * У каждого токена {@code venueId=1} и {@code hallId=1}: проверяем роль, а не владение.
 */
class RoleMatrixTest extends OrderApiTestBase {

    @ParameterizedTest(name = "{0} {1} {2} → {3}")
    @CsvSource({
            // гость
            "ANON,          GET,  /api/board,                  ok",
            "ANON,          GET,  /api/reviews,                ok",
            "ANON,          POST, /api/reviews,                401",
            "WAITER,        POST, /api/reviews,                403",
            // клиент
            "CUSTOMER,      GET,  /api/me/orders,              ok",
            "CASHIER,       GET,  /api/me/orders,              403",
            "ANON,          GET,  /api/me/orders,              401",
            // кухня: повар и менеджер точки
            "COOK,          GET,  /api/kitchen/orders,         ok",
            "VENUE_MANAGER, GET,  /api/kitchen/orders,         ok",
            "WAITER,        GET,  /api/kitchen/orders,         403",
            // отзывы точки — только менеджер
            "VENUE_MANAGER, GET,  /api/manage/reviews,         ok",
            "COOK,          GET,  /api/manage/reviews,         403",
            // официант
            "WAITER,        GET,  /api/waiter/ready,           ok",
            "WAITER,        GET,  /api/visits,                 ok",
            "CASHIER,       GET,  /api/waiter/ready,           403",
            "COOK,          GET,  /api/visits,                 403",
            // общее для смены
            "WAITER,        GET,  /api/staff/shifts/me,        ok",
            "COOK,          GET,  /api/staff/shifts/me,        ok",
            "CUSTOMER,      GET,  /api/staff/shifts/me,        403",
            "ADMIN,         GET,  /api/staff/shifts/me,        403",
            // касса; курьеры — касса и админ
            "CASHIER,       GET,  /api/cashier/orders,         ok",
            "WAITER,        GET,  /api/cashier/orders,         403",
            "CASHIER,       GET,  /api/admin/couriers,         ok",
            "ADMIN,         GET,  /api/admin/couriers,         ok",
            "WAITER,        GET,  /api/admin/couriers,         403",
            // «Зал»: админ и админ этажа
            "FLOOR_ADMIN,   GET,  /api/admin/floor,            ok",
            "CASHIER,       GET,  /api/admin/floor,            403",
            // список заказов: URL — админ и менеджер, @PreAuthorize — менеджер только своей точки
            "ADMIN,         GET,  /api/admin/orders,           ok",
            "VENUE_MANAGER, GET,  /api/admin/orders?venueId=1, ok",
            "VENUE_MANAGER, GET,  /api/admin/orders?venueId=2, 403",
            "VENUE_MANAGER, GET,  /api/admin/orders,           403",
            "CASHIER,       GET,  /api/admin/orders,           403",
            // остальное в /api/admin — только админ
            "ADMIN,         GET,  /api/admin/audit,            ok",
            "FLOOR_ADMIN,   GET,  /api/admin/audit,            403",
            "ANON,          GET,  /api/admin/audit,            401",
            // метрики — только админ (ЛР 9)
            "ADMIN,         GET,  /actuator/metrics,           ok",
            "COOK,          GET,  /actuator/metrics,           403",
    })
    void roleGetsExpectedCode(String role, String method, String path, String expected) throws Exception {
        if (expected.equals("ok")) {
            assertThat(method).as("«пропущен» проверяем без изменения данных").isEqualTo("GET");
        }
        MockHttpServletRequestBuilder request = request(HttpMethod.valueOf(method), path)
                .contentType(MediaType.APPLICATION_JSON).content("{}");
        if (!role.equals("ANON")) {
            request.header("Authorization",
                    "Bearer " + TestJwt.access("1", role, Map.of("venueId", 1, "hallId", 1)));
        }
        int status = mvc.perform(request).andReturn().getResponse().getStatus();
        if (expected.equals("ok")) {
            assertThat(status).as("роль %s пропущена на %s %s", role, method, path).isNotIn(401, 403);
        } else {
            assertThat(status).isEqualTo(Integer.parseInt(expected));
        }
    }
}
