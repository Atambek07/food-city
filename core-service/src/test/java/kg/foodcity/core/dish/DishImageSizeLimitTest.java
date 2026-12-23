package kg.foodcity.core.dish;

import static org.assertj.core.api.Assertions.assertThat;

import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUser;
import kg.foodcity.core.auth.Role;
import kg.foodcity.core.common.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.LinkedMultiValueMap;

/**
 * Файл больше 10 МБ режет сам Spring (spring.servlet.multipart) ещё до контроллера: 413 в формате ProblemDetail.
 * Это видно только на настоящем HTTP-сервере — MockMvc лимиты multipart не применяет.
 * <p>
 * max-swallow-size=-1 только в этом тесте: по умолчанию Tomcat дочитывает за клиентом не больше 2 МБ лишнего тела,
 * а дальше закрывает соединение, и клиент вместо 413 может увидеть обрыв. Здесь проверяем сам ответ Spring.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.tomcat.max-swallow-size=-1")
@Import(TestcontainersConfiguration.class)
class DishImageSizeLimitTest {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JwtService jwtService;

    @Test
    void fileBiggerThan10MbIs413ProblemDetail() {
        LinkedMultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(new byte[10 * 1024 * 1024 + 1]) {
            @Override
            public String getFilename() {
                return "huge.png";
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.setBearerAuth(managerToken());

        ResponseEntity<String> response = http.postForEntity("/api/manage/dishes/1/image",
                new HttpEntity<>(form, headers), String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(413);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).contains("\"status\":413");
    }

    /** Настоящий подписанный токен менеджера: через HTTP-сервер поддельный JWT из MockMvc не пройдёт. */
    private String managerToken() {
        AppUser manager = new AppUser();
        ReflectionTestUtils.setField(manager, "id", 1L);
        manager.setRole(Role.VENUE_MANAGER);
        manager.setVenueId(1L);
        return jwtService.access(manager);
    }
}
