package kg.foodcity.order.common.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.sql.SQLException;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Каждое исключение превращается в ProblemDetail с правильным кодом и полями (architecture.md §9). */
class GlobalExceptionHandlerTest {

    record Body(@NotBlank(message = "Укажите имя") String name) {
    }

    @RestController
    static class ThrowingController {
        @GetMapping("/bad") void bad() { throw new BadRequestException("Плохие данные"); }
        @GetMapping("/forbidden") void forbidden() { throw new ForbiddenException("Чужая точка"); }
        @GetMapping("/missing") void missing() { throw new NotFoundException("Точка не найдена"); }
        @GetMapping("/conflict") void conflict() { throw new ConflictException("Дубликат"); }
        @GetMapping("/lock") void lock() { throw new ObjectOptimisticLockingFailureException(Object.class, 1L); }
        @GetMapping("/unique") void unique() {
            throw new DataIntegrityViolationException("dup", new SQLException("duplicate key", "23505"));
        }
        @GetMapping("/not-null") void notNull() {
            throw new DataIntegrityViolationException("null", new SQLException("null value", "23502"));
        }
        @GetMapping("/constraint") void constraint() { throw new ConstraintViolationException("bad", Set.of()); }
        @GetMapping("/no-auth") void noAuth() { throw new BadCredentialsException("нет токена"); }
        @GetMapping("/denied") void denied() { throw new AccessDeniedException("роль не та"); }
        @GetMapping("/boom") void boom() { throw new IllegalStateException("секрет из стека"); }
        @GetMapping("/num/{n}") void num(@PathVariable Long n) { }
        @PostMapping("/body") void body(@Valid @RequestBody Body body) { }
    }

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
            .setControllerAdvice(new GlobalExceptionHandler(new kg.foodcity.order.common.i18n.ErrorTexts(new com.fasterxml.jackson.databind.ObjectMapper())))
            .build();

    @Test
    void validationErrorListsFields() throws Exception {
        mvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("/problems/validation"))
                .andExpect(jsonPath("$.title").value("Ошибка в данных"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.instance").value("/body"))
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].message").value("Укажите имя"));
    }

    @Test
    void kyrgyzRequestGetsKyrgyzTexts() throws Exception {
        mvc.perform(get("/missing").header("Accept-Language", "kg"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Ашкана табылган жок"))
                .andExpect(jsonPath("$.title").value("Табылган жок"));
        mvc.perform(post("/body").header("Accept-Language", "ky").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(jsonPath("$.errors[0].message").value("Атыңызды көрсөтүңүз"));
        mvc.perform(get("/num/abc").header("Accept-Language", "kg"))
                .andExpect(jsonPath("$.detail").value("n параметринин мааниси туура эмес"));
        mvc.perform(get("/denied").header("Accept-Language", "kg"))
                .andExpect(jsonPath("$.detail").value("Укук жетишсиз"));
        // без заголовка и с ru — по-русски, как раньше
        mvc.perform(get("/missing").header("Accept-Language", "ru"))
                .andExpect(jsonPath("$.detail").value("Точка не найдена"));
    }

    @Test
    void brokenJsonIs400() throws Exception {
        mvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON).content("{oops"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"));
    }

    @Test
    void wrongPathVariableTypeIs400() throws Exception {
        mvc.perform(get("/num/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Неверное значение параметра n"));
    }

    @Test
    void constraintViolationIs400() throws Exception {
        mvc.perform(get("/constraint"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void apiExceptionsKeepTheirStatusAndCode() throws Exception {
        mvc.perform(get("/bad")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/bad-request"));
        mvc.perform(get("/forbidden")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("/problems/forbidden"))
                .andExpect(jsonPath("$.detail").value("Чужая точка"));
        mvc.perform(get("/missing")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"))
                .andExpect(jsonPath("$.instance").value("/missing"));
        mvc.perform(get("/conflict")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/conflict"));
    }

    @Test
    void optimisticLockIs409() throws Exception {
        mvc.perform(get("/lock"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/conflict"))
                .andExpect(jsonPath("$.detail").value("Объект уже изменил другой пользователь, обновите страницу"));
    }

    @Test
    void uniqueViolationIs409() throws Exception {
        mvc.perform(get("/unique"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Такая запись уже есть"));
    }

    @Test
    void securityExceptionsAre401And403() throws Exception {
        mvc.perform(get("/no-auth"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("/problems/unauthorized"));
        mvc.perform(get("/denied"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("/problems/forbidden"));
    }

    @Test
    void otherDbConstraintIs500() throws Exception {
        mvc.perform(get("/not-null"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("Внутренняя ошибка сервера"));
    }

    @Test
    void unexpectedErrorIs500WithoutInternals() throws Exception {
        mvc.perform(get("/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("Внутренняя ошибка сервера"));
    }

    @Test
    void wrongHttpMethodKeeps405() throws Exception {
        mvc.perform(post("/missing"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.type").value("/problems/method-not-allowed"));
    }
}
