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
import kg.foodcity.core.hall.HallRepository;
import kg.foodcity.core.table.DiningTableRepository;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** /api/manage/cooks: менеджер видит, добавляет и отключает только поваров своей точки (ТЗ §4). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ManagerCookApiTest {

    private static final String URL = "/api/manage/cooks";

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

    Long kese;
    Long tezTez;
    String managerToken;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        tableRepository.deleteAll();
        hallRepository.deleteAll();
        venueRepository.deleteAll();
        kese = saveVenue("kese");
        tezTez = saveVenue("tez-tez");
        managerToken = jwtService.access(saveUser("+996700000001", Role.VENUE_MANAGER, kese));
    }

    // БД общая: сотрудники со ссылкой на точку мешают тестам, которые удаляют точки (VenueApiTest)
    @AfterEach
    void cleanUp() {
        userRepository.deleteAll();
    }

    @Test
    void managerCreatesCookOfOwnVenueWhoCanLogIn() throws Exception {
        // роль и точку из тела не берём: менеджер не может создать менеджера или повара чужой точки
        send(post(URL), "{\"phone\":\"+996700000002\",\"name\":\"Бакыт\",\"password\":\"cook-pass-1\","
                + "\"role\":\"VENUE_MANAGER\",\"venueId\":" + tezTez + "}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("COOK"))
                .andExpect(jsonPath("$.venueId").value(kese))
                .andExpect(jsonPath("$.active").value(true));

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"+996700000002\",\"password\":\"cook-pass-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.venueId").value(kese));
    }

    @Test
    void listShowsOnlyCooksOfOwnVenue() throws Exception {
        saveUser("+996700000003", Role.COOK, kese);
        saveUser("+996700000004", Role.COOK, tezTez);
        saveUser("+996700000005", Role.VENUE_MANAGER, kese);

        mvc.perform(auth(get(URL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].phone").value("+996700000003"));
    }

    @Test
    void managerDeactivatesOwnCookAndKeepsPassword() throws Exception {
        AppUser cook = saveUser("+996700000006", Role.COOK, kese);

        send(put(URL + "/" + cook.getId()), "{\"phone\":\"+996700000006\",\"name\":\"Новое имя\",\"active\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.name").value("Новое имя"))
                .andExpect(jsonPath("$.role").value("COOK"));

        AppUser saved = userRepository.findById(cook.getId()).orElseThrow();
        assertThat(passwordEncoder.matches("pass-1234", saved.getPasswordHash())).isTrue();
        assertThat(saved.getVenueId()).isEqualTo(kese);
    }

    @Test
    void foreignCookOrOtherRoleIs403AndUnknownIs404() throws Exception {
        AppUser foreignCook = saveUser("+996700000007", Role.COOK, tezTez);
        AppUser cashier = saveUser("+996700000008", Role.CASHIER, null);
        String body = "{\"phone\":\"+996700000009\",\"name\":\"Взлом\",\"active\":false}";

        send(put(URL + "/" + foreignCook.getId()), body).andExpect(status().isForbidden());
        send(put(URL + "/" + cashier.getId()), body).andExpect(status().isForbidden());
        send(put(URL + "/999999"), body).andExpect(status().isNotFound());
        assertThat(userRepository.findById(foreignCook.getId()).orElseThrow().isActive()).isTrue();
        assertThat(userRepository.findById(cashier.getId()).orElseThrow().getRole()).isEqualTo(Role.CASHIER);
    }

    @Test
    void validationAndBusyPhone() throws Exception {
        saveUser("+996700000010", Role.CASHIER, null);

        send(post(URL), "{\"phone\":\"+996700000011\",\"name\":\"Без пароля\"}").andExpect(status().isBadRequest());
        send(post(URL), "{\"phone\":\"700\",\"name\":\"Телефон\",\"password\":\"cook-pass-1\"}")
                .andExpect(status().isBadRequest());
        send(post(URL), "{\"phone\":\"+996700000010\",\"name\":\"Занят\",\"password\":\"cook-pass-1\"}")
                .andExpect(status().isConflict());
        assertThat(userRepository.findByPhone("+996700000011")).isEmpty();
    }

    @Test
    void onlyVenueManagerHasAccess() throws Exception {
        String cookToken = jwtService.access(saveUser("+996700000012", Role.COOK, kese));
        String adminToken = jwtService.access(saveUser("+996700000013", Role.ADMIN, null));

        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mvc.perform(get(URL).header("Authorization", "Bearer " + cookToken)).andExpect(status().isForbidden());
        // ADMIN без доступа к /api/manage/** (решение владельца 2026-12-22), у него есть /api/admin/users
        mvc.perform(get(URL).header("Authorization", "Bearer " + adminToken)).andExpect(status().isForbidden());
        mvc.perform(auth(delete(URL + "/1"))).andExpect(status().isMethodNotAllowed());
    }

    private Long saveVenue(String slug) {
        Venue venue = new Venue();
        venue.setSlug(slug);
        venue.setNameKg(slug);
        venue.setNameRu(slug);
        return venueRepository.save(venue).getId();
    }

    private AppUser saveUser(String phone, Role role, Long venue) {
        AppUser user = new AppUser();
        user.setPhone(phone);
        user.setName(role.name());
        user.setPasswordHash(passwordEncoder.encode("pass-1234"));
        user.setRole(role);
        user.setVenueId(venue);
        return userRepository.save(user);
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + managerToken);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String json) throws Exception {
        return mvc.perform(auth(request).contentType(MediaType.APPLICATION_JSON).content(json));
    }
}
