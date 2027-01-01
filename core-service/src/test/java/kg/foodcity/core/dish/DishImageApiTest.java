package kg.foodcity.core.dish;

import static kg.foodcity.core.StaffTokens.manager;
import static kg.foodcity.core.StaffTokens.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.file.TestImages;
import kg.foodcity.core.venue.Venue;
import kg.foodcity.core.venue.VenueRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * API-тест фото блюда: загрузка multipart → файл на диске → открывается по image_url без входа.
 * Лимит Spring 10 МБ (413) MockMvc не применяет — его проверяет {@link DishImageSizeLimitTest} на настоящем сервере.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DishImageApiTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    DishRepository dishRepository;

    @Autowired
    CategoryRepository categoryRepository;

    @Autowired
    VenueRepository venueRepository;

    @Autowired
    AppUserRepository userRepository;

    @Autowired
    DishService dishService;

    @Autowired
    TransactionTemplate transactionTemplate;

    @Value("${app.files-dir}")
    String filesDir;

    Long kese;
    Long tezTez;
    Long dishId;

    @BeforeEach
    void setUp() {
        cleanUp();
        userRepository.deleteAll();
        venueRepository.deleteAll();
        kese = saveVenue("kese");
        tezTez = saveVenue("tez-tez");
        dishId = saveDish(kese);
    }

    // БД общая для всех тестов: категории и блюда не оставляем, иначе чужие тесты не смогут удалить точки
    @AfterEach
    void cleanUp() {
        dishRepository.deleteAll();
        categoryRepository.deleteAll();
    }

    @Test
    void photoIsUploadedAndOpensByImageUrlWithoutLogin() throws Exception {
        String imageUrl = imageUrlOf(upload(dishId, "lagman.png", TestImages.png(), manager(kese))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(dishId))
                .andExpect(jsonPath("$.imageUrl").value(org.hamcrest.Matchers.matchesPattern(
                        "/files/dishes/[0-9a-f-]{36}\\.png")))
                // фото — тоже изменение блюда: version выросла
                .andExpect(jsonPath("$.version").value(1)));

        assertThat(dishRepository.findById(dishId)).get().extracting(Dish::getImageUrl).isEqualTo(imageUrl);
        mvc.perform(get(imageUrl))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                // имя не меняется никогда — браузер хранит фото год и не спрашивает сервер снова
                .andExpect(header().string("Cache-Control", "max-age=31536000, public, immutable"))
                .andExpect(content().bytes(TestImages.png()));
    }

    @Test
    void smallCopyIsMadeInBackgroundAndServedBySizeSmall() throws Exception {
        String imageUrl = imageUrlOf(upload(dishId, "lagman.png", TestImages.png(), manager(kese)));
        String fileName = imageUrl.substring(imageUrl.lastIndexOf('/') + 1);

        // пока копии нет — 302 на само фото без кэша; копию делает пул thumbnailExecutor после коммита (до 5 с)
        long deadline = System.currentTimeMillis() + 5_000;
        MockHttpServletResponse response;
        do {
            response = mvc.perform(get(imageUrl).param("size", "small")).andReturn().getResponse();
            if (response.getStatus() == 302) {
                assertThat(response.getHeader("Location")).isEqualTo(fileName);
                assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
                Thread.sleep(50);
            }
        } while (response.getStatus() == 302 && System.currentTimeMillis() < deadline);

        // копия готова — forward на неё (MockMvc forward только записывает, поэтому копию запрашиваем отдельно)
        String smallUrl = imageUrl.replace(".png", ".small.jpg");
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getForwardedUrl()).isEqualTo(smallUrl);
        mvc.perform(get(smallUrl)).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/jpeg"))
                .andExpect(header().string("Cache-Control", "max-age=31536000, public, immutable"));
        // без параметра — исходное фото, как раньше
        mvc.perform(get(imageUrl)).andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/png"));
    }

    @Test
    void sizeSmallOfUnknownPhotoIs404() throws Exception {
        mvc.perform(get("/files/dishes/00000000-0000-0000-0000-000000000000.png").param("size", "small"))
                .andExpect(status().isNotFound());
    }

    @Test
    void unknownPhotoIs404WithoutLogin() throws Exception {
        mvc.perform(get("/files/dishes/00000000-0000-0000-0000-000000000000.png"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/files/no-such-folder/x.png")).andExpect(status().isNotFound());
    }

    @Test
    void jpegAndWebpAreAccepted() throws Exception {
        upload(dishId, "a.jpg", TestImages.jpeg(), manager(kese))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imageUrl").value(org.hamcrest.Matchers.endsWith(".jpg")));
        upload(dishId, "a.webp", TestImages.webp(), manager(kese))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imageUrl").value(org.hamcrest.Matchers.endsWith(".webp")));
    }

    @Test
    void newPhotoReplacesOldFile() throws Exception {
        String first = imageUrlOf(upload(dishId, "a.png", TestImages.png(), manager(kese)));
        String second = imageUrlOf(upload(dishId, "b.jpg", TestImages.jpeg(), manager(kese)));

        assertThat(second).isNotEqualTo(first);
        mvc.perform(get(first)).andExpect(status().isNotFound());
        mvc.perform(get(second)).andExpect(status().isOk());
    }

    @Test
    void otherFormatOrBiggerThan5MbIs400() throws Exception {
        upload(dishId, "photo.gif", TestImages.gif(), manager(kese))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/bad-request"))
                .andExpect(jsonPath("$.detail").value("Фото должно быть в формате JPEG, PNG или WebP"));
        // имя .jpg не помогает: внутри текст
        upload(dishId, "photo.jpg", "not an image".getBytes(), manager(kese))
                .andExpect(status().isBadRequest());

        byte[] big = new byte[5 * 1024 * 1024 + 1];
        System.arraycopy(TestImages.png(), 0, big, 0, TestImages.png().length);
        upload(dishId, "big.png", big, manager(kese))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Фото больше 5 МБ"));

        assertThat(dishRepository.findById(dishId)).get().extracting(Dish::getImageUrl).isNull();
    }

    @Test
    void missingFilePartIs400() throws Exception {
        mvc.perform(multipart("/api/manage/dishes/{id}/image", dishId).with(manager(kese)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void otherVenueUnknownDishAndWrongRole() throws Exception {
        upload(dishId, "a.png", TestImages.png(), manager(tezTez)).andExpect(status().isForbidden());
        upload(999999L, "a.png", TestImages.png(), manager(kese)).andExpect(status().isNotFound());
        upload(dishId, "a.png", TestImages.png(), null).andExpect(status().isUnauthorized());
        upload(dishId, "a.png", TestImages.png(), staff("COOK", kese)).andExpect(status().isForbidden());
        assertThat(dishRepository.findById(dishId)).get().extracting(Dish::getImageUrl).isNull();
    }

    @Test
    void deletingDishDeletesItsPhoto() throws Exception {
        String imageUrl = imageUrlOf(upload(dishId, "a.png", TestImages.png(), manager(kese)));

        mvc.perform(delete("/api/manage/dishes/{id}", dishId).with(manager(kese))).andExpect(status().isNoContent());

        mvc.perform(get(imageUrl)).andExpect(status().isNotFound());
    }

    @Test
    void whenTransactionRollsBackOldPhotoStaysAndNewFileIsRemoved() throws Exception {
        String oldUrl = imageUrlOf(upload(dishId, "a.png", TestImages.png(), manager(kese)));
        Path dishes = Path.of(filesDir).toAbsolutePath().resolve("dishes");
        Set<String> filesBefore = originals(dishes);
        loginAsManager(kese);
        try {
            // загрузка прошла, но транзакция вокруг неё откатилась (например, упал следующий шаг)
            transactionTemplate.executeWithoutResult(status -> {
                dishService.uploadImage(dishId, new MockMultipartFile("file", "b.jpg", "image/jpeg", TestImages.jpeg()));
                status.setRollbackOnly();
            });
        } finally {
            SecurityContextHolder.clearContext();
        }

        assertThat(dishRepository.findById(dishId)).get().extracting(Dish::getImageUrl).isEqualTo(oldUrl);
        mvc.perform(get(oldUrl)).andExpect(status().isOk());
        // новых оригиналов нет; целиком каталог не сравниваем: пул после прошлых тестов дописывает копии
        // и удаляет заменённые фото, и число файлов плавает на ±1
        Set<String> added = new HashSet<>(originals(dishes));
        added.removeAll(filesBefore);
        assertThat(added).as("файл откатившейся загрузки удалён").isEmpty();
    }

    private static void loginAsManager(Long venueId) {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "HS256")
                .claim("role", "VENUE_MANAGER").claim("venueId", venueId).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    /** Имена оригиналов: копии {@code .small.jpg} пул делает после коммита, и они появляются посреди теста. */
    private static Set<String> originals(Path dir) throws Exception {
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(f -> f.getFileName().toString()).filter(n -> !n.contains(".small."))
                    .collect(Collectors.toSet());
        }
    }

    private ResultActions upload(Long id, String name, byte[] bytes, RequestPostProcessor auth) throws Exception {
        var request = multipart("/api/manage/dishes/{id}/image", id)
                .file(new MockMultipartFile("file", name, "application/octet-stream", bytes));
        return mvc.perform(auth == null ? request : request.with(auth));
    }

    private static String imageUrlOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.imageUrl");
    }

    private Long saveVenue(String slug) {
        Venue venue = new Venue();
        venue.setSlug(slug);
        venue.setNameKg(slug);
        venue.setNameRu(slug);
        return venueRepository.save(venue).getId();
    }

    private Long saveDish(Long venueId) {
        Category category = new Category();
        category.setVenueId(venueId);
        category.setNameKg("Горячее");
        category.setNameRu("Горячее");
        Dish dish = new Dish();
        dish.setVenueId(venueId);
        dish.setCategoryId(categoryRepository.save(category).getId());
        dish.setNameKg("Лагман");
        dish.setNameRu("Лагман");
        dish.setPrice(new BigDecimal("350.00"));
        dish.setPrepMinutes(20);
        return dishRepository.save(dish).getId();
    }
}
