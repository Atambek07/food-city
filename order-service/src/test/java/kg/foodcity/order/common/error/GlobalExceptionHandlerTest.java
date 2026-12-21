package kg.foodcity.order.common.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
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
        @GetMapping("/db") void db() { throw new DataIntegrityViolationException("duplicate key"); }
        @GetMapping("/constraint") void constraint() { throw new ConstraintViolationException("bad", Set.of()); }
        @GetMapping("/boom") void boom() { throw new IllegalStateException("секрет из стека"); }
        @GetMapping("/num/{n}") void num(@PathVariable Long n) { }
        @PostMapping("/body") void body(@Valid @RequestBody Body body) { }
    }

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
            .setControllerAdvice(new GlobalExceptionHandler())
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
    void optimisticLockAndDbConstraintAre409() throws Exception {
        mvc.perform(get("/lock")).andExpect(status().isConflict());
        mvc.perform(get("/db")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Данные конфликтуют с уже сохранёнными"));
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
