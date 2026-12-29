package kg.foodcity.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.common.security.JwtService;
import kg.foodcity.core.hall.Hall;
import kg.foodcity.core.hall.HallRepository;
import kg.foodcity.core.table.DiningTableRepository;
import kg.foodcity.core.venue.Venue;
import kg.foodcity.core.venue.VenueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** CRUD /api/admin/users через HTTP с настоящим токеном админа и БД. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AdminUserApiTest {

    private static final String URL = "/api/admin/users";

    @Autowired
    MockMvc mvc;

    @Autowired
    AppUserRepository userRepository;

    @Autowired
    VenueRepository venueRepository;

    @Autowired
    HallRepository hallRepository;

    @Autowired
    DiningTableRepository tableRepository;

    @Autowired
    JwtService jwtService;

    @Autowired
    PasswordEncoder passwordEncoder;

    AppUser admin;
    String adminToken;
    Long venueId;
    Long hallId;

    @BeforeEach
    void setUp() {
        // Порядок важен из-за внешних ключей: пользователи ссылаются на зал и точку, столы — на зал
        userRepository.deleteAll();
        tableRepository.deleteAll();
        hallRepository.deleteAll();
        venueRepository.deleteAll();
        Hall hall = new Hall();
        hall.setNameKg("1-кабат");
        hall.setNameRu("1 этаж");
        hall.setFloor((short) 1);
        hallId = hallRepository.save(hall).getId();
        admin = saveUser("+996700000001", Role.ADMIN, null);
        adminToken = jwtService.access(admin);
        Venue venue = new Venue();
        venue.setSlug("kese");
        venue.setNameKg("Кесе");
        venue.setNameRu("Кесе");
        venueId = venueRepository.save(venue).getId();
    }

    @Test
    void adminCreatesCookWhoCanLogIn() throws Exception {
        send(post(URL), cook("+996700000002", "cook-pass-1"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("COOK"))
                .andExpect(jsonPath("$.venueId").value(venueId))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"+996700000002\",\"password\":\"cook-pass-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("COOK"));
    }

    @Test
    void listFiltersByRoleAndGetReturnsOne() throws Exception {
        AppUser waiter = saveUser("+996700000003", Role.WAITER, null);
        mvc.perform(auth(get(URL).param("role", "WAITER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].hallId").value(hallId));
        mvc.perform(auth(get(URL))).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(auth(get(URL + "/" + waiter.getId()))).andExpect(jsonPath("$.phone").value("+996700000003"));
        mvc.perform(auth(get(URL + "/999999"))).andExpect(status().isNotFound());
    }

    @Test
    void missingVenueHallOrPasswordIs400() throws Exception {
        send(post(URL), body("+996700000004", "COOK", null, null, "pass-1234")).andExpect(status().isBadRequest());
        send(post(URL), body("+996700000004", "WAITER", null, null, "pass-1234")).andExpect(status().isBadRequest());
        send(post(URL), body("+996700000004", "COOK", 999999L, null, "pass-1234")).andExpect(status().isBadRequest());
        send(post(URL), body("+996700000004", "CASHIER", null, null, null)).andExpect(status().isBadRequest());
        assertThat(userRepository.findByPhone("+996700000004")).isEmpty();
    }

    @Test
    void waiterWithUnknownHallIs400AndWithExistingHallIsCreated() throws Exception {
        send(post(URL), body("+996700000012", "WAITER", null, 999999L, "pass-1234"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Зал с id 999999 не найден"));
        assertThat(userRepository.findByPhone("+996700000012")).isEmpty();

        send(post(URL), body("+996700000012", "WAITER", null, hallId, "pass-1234"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hallId").value(hallId));
    }

    @Test
    void floorAdminNeedsHallAndOnlyReadsHallsTablesAndBookings() throws Exception {
        send(post(URL), body("+996700000020", "FLOOR_ADMIN", null, null, "pass-1234"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Для роли FLOOR_ADMIN укажите зал (hallId)"));
        send(post(URL), body("+996700000020", "FLOOR_ADMIN", null, hallId, "pass-1234"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hallId").value(hallId));

        String floor = "Bearer " + jwtService.access(userRepository.findByPhone("+996700000020").orElseThrow());
        mvc.perform(get("/api/admin/halls").header("Authorization", floor)).andExpect(status().isOk());
        mvc.perform(get("/api/admin/tables").param("hallId", hallId.toString()).header("Authorization", floor))
                .andExpect(status().isOk());
        mvc.perform(get("/api/cashier/reservations").param("date", "2026-12-29").header("Authorization", floor))
                .andExpect(status().isOk());
        // менять залы, столы, брони и сотрудников — только общий админ
        mvc.perform(post("/api/admin/halls").header("Authorization", floor).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nameKg\":\"x\",\"nameRu\":\"x\",\"floor\":4}")).andExpect(status().isForbidden());
        mvc.perform(get(URL).header("Authorization", floor)).andExpect(status().isForbidden());
        mvc.perform(get("/api/cashier/reservations/1").header("Authorization", floor)).andExpect(status().isForbidden());
    }

    @Test
    void hallWithWaiterCannotBeDeleted() throws Exception {
        saveUser("+996700000013", Role.WAITER, null);

        mvc.perform(auth(delete("/api/admin/halls/" + hallId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("К залу привязаны официанты, сначала переведите их в другой зал"));
        assertThat(hallRepository.existsById(hallId)).isTrue();
    }

    @Test
    void venueAndHallAreClearedForOtherRoles() throws Exception {
        send(post(URL), body("+996700000005", "CASHIER", venueId, 7L, "pass-1234"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.venueId").doesNotExist())
                .andExpect(jsonPath("$.hallId").doesNotExist());
    }

    @Test
    void duplicatePhoneOrEmailIs409() throws Exception {
        send(post(URL), cook("+996700000001", "pass-1234")).andExpect(status().isConflict());
        admin.setEmail("admin@foodcity.kg");
        userRepository.save(admin);
        send(post(URL), "{\"phone\":\"+996700000006\",\"name\":\"Кассир\",\"email\":\"admin@foodcity.kg\","
                + "\"password\":\"pass-1234\",\"role\":\"CASHIER\"}").andExpect(status().isConflict());
    }

    @Test
    void updateKeepsPasswordWhenNullAndDisabledUserCannotLogIn() throws Exception {
        AppUser cashier = saveUser("+996700000007", Role.CASHIER, null);
        String before = cashier.getPasswordHash();
        send(put(URL + "/" + cashier.getId()), "{\"phone\":\"+996700000007\",\"name\":\"Новое имя\","
                + "\"role\":\"CASHIER\",\"active\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Новое имя"))
                .andExpect(jsonPath("$.active").value(false));
        assertThat(userRepository.findById(cashier.getId()).orElseThrow().getPasswordHash()).isEqualTo(before);

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"+996700000007\",\"password\":\"pass-1234\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void updateChangesPassword() throws Exception {
        AppUser cashier = saveUser("+996700000008", Role.CASHIER, null);
        send(put(URL + "/" + cashier.getId()), body("+996700000008", "CASHIER", null, null, "new-pass-99"))
                .andExpect(status().isOk());
        assertThat(passwordEncoder.matches("new-pass-99",
                userRepository.findById(cashier.getId()).orElseThrow().getPasswordHash())).isTrue();
    }

    @Test
    void updateToTakenPhoneIs409() throws Exception {
        AppUser cashier = saveUser("+996700000009", Role.CASHIER, null);
        send(put(URL + "/" + cashier.getId()), body("+996700000001", "CASHIER", null, null, null))
                .andExpect(status().isConflict());
        send(put(URL + "/999999"), body("+996700000010", "CASHIER", null, null, null))
                .andExpect(status().isNotFound());
    }

    @Test
    void adminCannotDemoteDisableOrDeleteSelf() throws Exception {
        String self = URL + "/" + admin.getId();
        send(put(self), body("+996700000001", "CASHIER", null, null, null)).andExpect(status().isConflict());
        send(put(self), "{\"phone\":\"+996700000001\",\"name\":\"Админ\",\"role\":\"ADMIN\",\"active\":false}")
                .andExpect(status().isConflict());
        mvc.perform(auth(delete(self))).andExpect(status().isConflict());
        send(put(self), "{\"phone\":\"+996700000001\",\"name\":\"Главный\",\"role\":\"ADMIN\"}")
                .andExpect(status().isOk());
    }

    @Test
    void deleteRemovesUser() throws Exception {
        AppUser cashier = saveUser("+996700000011", Role.CASHIER, null);
        mvc.perform(auth(delete(URL + "/" + cashier.getId()))).andExpect(status().isNoContent());
        assertThat(userRepository.findById(cashier.getId())).isEmpty();
        mvc.perform(auth(delete(URL + "/" + cashier.getId()))).andExpect(status().isNotFound());
    }

    @Test
    void nonAdminRolesAreForbidden() throws Exception {
        for (Role role : Role.values()) {
            if (role == Role.ADMIN) {
                continue;
            }
            AppUser user = saveUser("+99670000" + String.format("%04d", 100 + role.ordinal()), role, venueId);
            mvc.perform(get(URL).header("Authorization", "Bearer " + jwtService.access(user)))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
    }

    private AppUser saveUser(String phone, Role role, Long venue) {
        AppUser user = new AppUser();
        user.setPhone(phone);
        user.setName(role.name());
        user.setPasswordHash(passwordEncoder.encode("pass-1234"));
        user.setRole(role);
        if (role == Role.COOK || role == Role.VENUE_MANAGER) {
            user.setVenueId(venue == null ? venueId : venue);
        }
        if (role == Role.WAITER || role == Role.FLOOR_ADMIN) {
            user.setHallId(hallId);
        }
        return userRepository.save(user);
    }

    private String cook(String phone, String password) {
        return body(phone, "COOK", venueId, null, password);
    }

    private static String body(String phone, String role, Long venue, Long hall, String password) {
        return "{\"phone\":\"" + phone + "\",\"name\":\"Сотрудник\",\"role\":\"" + role + "\""
                + (venue == null ? "" : ",\"venueId\":" + venue)
                + (hall == null ? "" : ",\"hallId\":" + hall)
                + (password == null ? "" : ",\"password\":\"" + password + "\"") + "}";
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + adminToken);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String json) throws Exception {
        return mvc.perform(auth(request).contentType(MediaType.APPLICATION_JSON).content(json));
    }
}
