package kg.foodcity.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.common.security.JwtService;
import kg.foodcity.core.venue.Venue;
import kg.foodcity.core.venue.VenueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Регистрация, вход, refresh и /api/me через HTTP с настоящими токенами и БД. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuthApiTest {

    private static final String PHONE = "+996555123456";

    @Autowired
    MockMvc mvc;

    @Autowired
    AppUserRepository userRepository;

    @Value("${app.jwt-secret}")
    String secret;

    @Autowired
    VenueRepository venueRepository;

    @BeforeEach
    void cleanTables() {
        userRepository.deleteAll();
        venueRepository.deleteAll();
    }

    private static Venue venue() {
        Venue venue = new Venue();
        venue.setSlug("kese");
        venue.setNameKg("Кесе");
        venue.setNameRu("Кесе");
        return venue;
    }

    @Test
    void registerCreatesCustomerAndTokenOpensMe() throws Exception {
        String body = register(PHONE, "secret-123")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.user.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.user.lang").value("ru"))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        mvc.perform(get("/api/me").header("Authorization", "Bearer " + field(body, "$.accessToken")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value(PHONE));
    }

    @Test
    void duplicatePhoneIs409() throws Exception {
        register(PHONE, "secret-123").andExpect(status().isCreated());
        register(PHONE, "secret-456").andExpect(status().isConflict());
    }

    @Test
    void invalidRegistrationIs400WithFields() throws Exception {
        register("0555123456", "short")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'phone')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'password')]").exists());
    }

    @Test
    void loginChecksPasswordAndActiveFlag() throws Exception {
        register(PHONE, "secret-123");

        login(PHONE, "wrong-pass").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Неверный телефон или пароль"));
        login("+996700000000", "secret-123").andExpect(status().isUnauthorized());
        login(PHONE, "secret-123").andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").isString());

        AppUser user = userRepository.findByPhone(PHONE).orElseThrow();
        user.setActive(false);
        userRepository.save(user);
        login(PHONE, "secret-123").andExpect(status().isUnauthorized());
    }

    @Test
    void refreshGivesNewTokensAndRejectsAccessToken() throws Exception {
        String body = register(PHONE, "secret-123").andReturn().getResponse().getContentAsString();

        refresh(field(body, "$.refreshToken")).andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").isString());
        refresh(field(body, "$.accessToken")).andExpect(status().isUnauthorized());
        refresh("garbage").andExpect(status().isUnauthorized());
    }

    @Test
    void staleAccessHeaderDoesNotBreakRefresh() throws Exception {
        String body = register(PHONE, "secret-123").andReturn().getResponse().getContentAsString();

        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer expired-or-garbage")
                        .content("{\"refreshToken\": \"%s\"}".formatted(field(body, "$.refreshToken"))))
                .andExpect(status().isOk());
    }

    @Test
    void realCookTokenPassesStopListRuleButNotMenuRule() throws Exception {
        register(PHONE, "secret-123");
        AppUser cook = userRepository.findByPhone(PHONE).orElseThrow();
        cook.setRole(Role.COOK);
        cook.setVenueId(venueRepository.save(venue()).getId());
        userRepository.save(cook);
        String token = field(login(PHONE, "secret-123").andReturn().getResponse().getContentAsString(), "$.accessToken");

        mvc.perform(patch("/api/manage/dishes/1/availability").header("Authorization", "Bearer " + token))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotIn(401, 403));
        mvc.perform(get("/api/manage/categories").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void blankEmailIsStoredAsNull() throws Exception {
        postJson("/api/auth/register", """
                {"phone": "+996555000001", "name": "А", "password": "secret-123", "email": ""}
                """).andExpect(status().isCreated()).andExpect(jsonPath("$.user.email").isEmpty());
        postJson("/api/auth/register", """
                {"phone": "+996555000002", "name": "Б", "password": "secret-123", "email": ""}
                """).andExpect(status().isCreated());
    }

    @Test
    void passwordChangeRevokesOldRefreshTokens() throws Exception {
        String body = register(PHONE, "secret-123").andReturn().getResponse().getContentAsString();
        String oldRefresh = field(body, "$.refreshToken");

        // другое поле пользователя сессии не рвёт
        AppUser user = userRepository.findByPhone(PHONE).orElseThrow();
        user.setName("Новое имя");
        userRepository.save(user);
        refresh(oldRefresh).andExpect(status().isOk());

        user = userRepository.findByPhone(PHONE).orElseThrow();
        user.setPasswordHash(user.getPasswordHash());
        userRepository.save(user);
        refresh(oldRefresh).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Пароль изменён, войдите заново"));

        String fresh = login(PHONE, "secret-123").andReturn().getResponse().getContentAsString();
        refresh(field(fresh, "$.refreshToken")).andExpect(status().isOk());
    }

    @Test
    void refreshTokenCannotBeUsedAsAccess() throws Exception {
        String body = register(PHONE, "secret-123").andReturn().getResponse().getContentAsString();

        mvc.perform(get("/api/me").header("Authorization", "Bearer " + field(body, "$.refreshToken")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void missingOrExpiredTokenIs401ProblemDetail() throws Exception {
        mvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("/problems/unauthorized"))
                .andExpect(jsonPath("$.instance").value("/api/me"));

        register(PHONE, "secret-123");
        AppUser user = userRepository.findByPhone(PHONE).orElseThrow();
        // токен выпущен час назад, жил 15 минут
        Clock hourAgo = Clock.fixed(Instant.now().minus(Duration.ofHours(1)), ZoneId.of("Asia/Bishkek"));
        String expired = new JwtService(secret, Duration.ofMinutes(15), Duration.ofDays(30), hourAgo).access(user);
        mvc.perform(get("/api/me").header("Authorization", "Bearer " + expired)).andExpect(status().isUnauthorized());
    }

    private ResultActions register(String phone, String password) throws Exception {
        return postJson("/api/auth/register", """
                {"phone": "%s", "name": "Айбек", "password": "%s"}
                """.formatted(phone, password));
    }

    private ResultActions login(String phone, String password) throws Exception {
        return postJson("/api/auth/login", """
                {"phone": "%s", "password": "%s"}
                """.formatted(phone, password));
    }

    private ResultActions refresh(String token) throws Exception {
        return postJson("/api/auth/refresh", """
                {"refreshToken": "%s"}
                """.formatted(token));
    }

    private ResultActions postJson(String url, String json) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String field(String json, String path) {
        return JsonPath.read(json, path);
    }
}
