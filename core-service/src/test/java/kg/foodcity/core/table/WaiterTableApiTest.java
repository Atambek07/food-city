package kg.foodcity.core.table;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.hall.Hall;
import kg.foodcity.core.hall.HallRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** {@code GET /api/waiter/tables?number=}: официант видит только включённые столы своего зала (AT-04c). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class WaiterTableApiTest {

    private static final String URL = "/api/waiter/tables";

    @Autowired
    MockMvc mvc;

    @Autowired
    DiningTableRepository tableRepository;

    @Autowired
    HallRepository hallRepository;

    @Autowired
    AppUserRepository userRepository;

    Long hall1;
    Long hall2;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        tableRepository.deleteAll();
        hallRepository.deleteAll();
        hall1 = saveHall(1);
        hall2 = saveHall(2);
        tableRepository.save(table(hall1, "1-07", "w".repeat(22), true));
        tableRepository.save(table(hall1, "1-08", "x".repeat(22), false));
        tableRepository.save(table(hall2, "2-01", "y".repeat(22), true));
    }

    @Test
    void findsActiveTableOfOwnHall() throws Exception {
        mvc.perform(get(URL).param("number", " 1-07 ").with(waiter(hall1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.number").value("1-07"))
                .andExpect(jsonPath("$.hallId").value(hall1))
                .andExpect(jsonPath("$.qrToken").value("w".repeat(22)));
    }

    @Test
    void otherHallInactiveAndMissingAreSame404() throws Exception {
        for (String number : new String[] {"2-01", "1-08", "9-99"}) {
            mvc.perform(get(URL).param("number", number).with(waiter(hall1)))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void numberIsRequired() throws Exception {
        mvc.perform(get(URL).with(waiter(hall1))).andExpect(status().isBadRequest());
    }

    @Test
    void onlyWaiterWithHall() throws Exception {
        mvc.perform(get(URL).param("number", "1-07")).andExpect(status().isUnauthorized());
        mvc.perform(get(URL).param("number", "1-07").with(jwt().jwt(j -> j.subject("5").claim("role", "CASHIER"))
                        .authorities(new SimpleGrantedAuthority("ROLE_CASHIER"))))
                .andExpect(status().isForbidden());
        mvc.perform(get(URL).param("number", "1-07").with(jwt().jwt(j -> j.subject("6").claim("role", "WAITER"))
                        .authorities(new SimpleGrantedAuthority("ROLE_WAITER"))))
                .andExpect(status().isForbidden());
    }

    private static RequestPostProcessor waiter(Long hallId) {
        return jwt().jwt(j -> j.subject("9").claim("role", "WAITER").claim("hallId", hallId))
                .authorities(new SimpleGrantedAuthority("ROLE_WAITER"));
    }

    private Long saveHall(int floor) {
        Hall hall = new Hall();
        hall.setNameKg(floor + "-кабат");
        hall.setNameRu(floor + " этаж");
        hall.setFloor((short) floor);
        return hallRepository.save(hall).getId();
    }

    private static DiningTable table(Long hallId, String number, String token, boolean active) {
        DiningTable table = new DiningTable();
        table.setHallId(hallId);
        table.setNumber(number);
        table.setCapacity(4);
        table.setQrToken(token);
        table.setActive(active);
        return table;
    }
}
