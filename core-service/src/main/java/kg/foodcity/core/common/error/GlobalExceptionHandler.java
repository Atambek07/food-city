package kg.foodcity.core.common.error;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import kg.foodcity.core.common.i18n.ErrorTexts;
import kg.foodcity.core.common.logging.RequestLogFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Единый формат ошибок всего сервиса — ProblemDetail (RFC 9457), см. architecture.md §9.
 * <p>
 * Родитель {@link ResponseEntityExceptionHandler} уже знает стандартные ошибки Spring MVC (кривой JSON, 404 пути,
 * 405 метода и т.д.) и их коды; здесь мы только приводим ответ к нашему виду: {@code type = /problems/<код>},
 * русский {@code title}, {@code instance} = путь запроса.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** Тексты пишем по-русски; на кыргызский переводит {@link ErrorTexts} по Accept-Language запроса. */
    private final ErrorTexts texts;

    public GlobalExceptionHandler(ErrorTexts texts) {
        this.texts = texts;
    }

    private static final Map<HttpStatus, String> TITLES = Map.of(
            HttpStatus.BAD_REQUEST, "Ошибка в данных",
            HttpStatus.UNAUTHORIZED, "Нужен вход",
            HttpStatus.FORBIDDEN, "Нет доступа",
            HttpStatus.NOT_FOUND, "Не найдено",
            HttpStatus.CONFLICT, "Действие недоступно",
            HttpStatus.TOO_MANY_REQUESTS, "Слишком много запросов",
            HttpStatus.SERVICE_UNAVAILABLE, "Сервис временно недоступен",
            HttpStatus.INTERNAL_SERVER_ERROR, "Ошибка сервера");

    /** SQLState PostgreSQL «нарушено ограничение UNIQUE». */
    private static final String UNIQUE_VIOLATION = "23505";

    /** SQLState PostgreSQL «нарушено ограничение EXCLUDE» — пересечение броней (ADR 0004). */
    private static final String EXCLUSION_VIOLATION = "23P01";

    /** Ошибка поля для массива {@code errors}. */
    public record FieldError(String field, String message) {
    }

    @ExceptionHandler(ApiException.class)
    ProblemDetail handleApi(ApiException ex, HttpServletRequest request) {
        return problem(ex.getStatus(), ex.getCode(), ex.getMessage(), request.getRequestURI());
    }

    /** Ошибки валидации параметров метода ({@code @Validated} на сервисе или контроллере). */
    @ExceptionHandler(ConstraintViolationException.class)
    ProblemDetail handleConstraintViolation(ConstraintViolationException ex, HttpServletRequest request) {
        List<FieldError> errors = ex.getConstraintViolations().stream()
                .map(v -> new FieldError(v.getPropertyPath().toString(), texts.localize(v.getMessage())))
                .toList();
        return validation(errors, request.getRequestURI());
    }

    /**
     * Два пользователя изменили один объект одновременно ({@code @Version}): второй получает 409, а не 500.
     * Поле {@code @Version} появится в таблицах, где меняют статус (dish, reservation, заказы — db/*.md).
     */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ProblemDetail handleOptimisticLock(ObjectOptimisticLockingFailureException ex, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, "conflict",
                "Объект уже изменил другой пользователь, обновите страницу", request.getRequestURI());
    }

    /**
     * Нарушен UNIQUE — гонка двух запросов, которую сервис не успел поймать проверкой (например, два одинаковых
     * slug одновременно): это 409. Остальные нарушения (NOT NULL, CHECK, FK) — ошибка нашего кода, поэтому 500.
     * EXCLUDE (23P01) есть только у броней: стол или зона уже заняты на это время другой заявкой (гонка двух броней).
     * Текст SQL-ошибки наружу не отдаём: в нём имена таблиц.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
        if (ex.getMostSpecificCause() instanceof SQLException sql && UNIQUE_VIOLATION.equals(sql.getSQLState())) {
            log.info("Нарушен UNIQUE: {}", sql.getMessage());
            return problem(HttpStatus.CONFLICT, "conflict",
                    "Такая запись уже есть", request.getRequestURI());
        }
        if (ex.getMostSpecificCause() instanceof SQLException sql && EXCLUSION_VIOLATION.equals(sql.getSQLState())) {
            log.info("Нарушен EXCLUDE: {}", sql.getMessage());
            // свой type: фронт брони предлагает похожие свободные места только на этот конфликт (AT-10c)
            return problem(HttpStatus.CONFLICT, "place-taken",
                    "Это место уже забронировали на это время, выберите другое", request.getRequestURI());
        }
        return handleUnexpected(ex, request);
    }

    /**
     * Строку держит другая транзакция дольше {@code lock_timeout} (бронь): 409 «повторите», а не 500. Свой type
     * {@code conflict-retry}: order повторяет такой deposit-paid, а не возвращает деньги (контракт AT-10b).
     */
    @ExceptionHandler(org.springframework.dao.PessimisticLockingFailureException.class)
    ProblemDetail handleLockTimeout(org.springframework.dao.PessimisticLockingFailureException ex,
            HttpServletRequest request) {
        log.info("Блокировка не получена: {}", ex.getMessage());
        return problem(HttpStatus.CONFLICT, "conflict-retry",
                "Эту бронь сейчас меняют, повторите через несколько секунд", request.getRequestURI());
    }

    /** Нет токена, он неверен или истёк (сюда же их передаёт SecurityConfig). */
    @ExceptionHandler(AuthenticationException.class)
    ProblemDetail handleAuthentication(AuthenticationException ex, HttpServletRequest request) {
        return problem(HttpStatus.UNAUTHORIZED, "unauthorized",
                "Нужен вход: токена нет, он неверен или истёк", request.getRequestURI());
    }

    /** Вход выполнен, но у роли нет доступа к этому пути. */
    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        return problem(HttpStatus.FORBIDDEN, "forbidden", "Недостаточно прав", request.getRequestURI());
    }

    /** Всё непредвиденное — 500 без подробностей наружу, полный стек — в лог. */
    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Необработанная ошибка на {}", request.getRequestURI(), ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal",
                "Внутренняя ошибка сервера", request.getRequestURI());
    }

    /** Bean Validation на теле запроса ({@code @Valid @RequestBody}). */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldError> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> new FieldError(e.getField(), texts.localize(e.getDefaultMessage())))
                .toList();
        return ResponseEntity.badRequest().body(validation(errors, path(request)));
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "validation",
                "Тело запроса не читается: проверьте JSON и типы полей", path(request)));
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "validation",
                "Неверное значение параметра " + ex.getPropertyName(), path(request)));
    }

    /** Остальные стандартные ошибки Spring MVC (404 пути, 405, 415...): код оставляем, вид ответа — наш. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        String detail = body instanceof ProblemDetail pd ? pd.getDetail() : null;
        String code = status.name().toLowerCase().replace('_', '-');
        return ResponseEntity.status(status).headers(headers).body(problem(status, code, detail, path(request)));
    }

    private ProblemDetail validation(List<FieldError> errors, String instance) {
        ProblemDetail pd = problem(HttpStatus.BAD_REQUEST, "validation", "Проверьте поля формы", instance);
        pd.setProperty("errors", errors);
        return pd;
    }

    private ProblemDetail problem(HttpStatus status, String code, String detail, String instance) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, texts.localize(detail));
        pd.setType(URI.create("/problems/" + code));
        pd.setTitle(texts.localize(TITLES.getOrDefault(status, status.getReasonPhrase())));
        pd.setInstance(URI.create(instance));
        // по этому id ошибку находят в логе (ЛР 9, задание 7)
        String requestId = MDC.get(RequestLogFilter.MDC_KEY);
        if (requestId != null) {
            pd.setProperty("requestId", requestId);
        }
        return pd;
    }

    private static String path(WebRequest request) {
        return ((ServletWebRequest) request).getRequest().getRequestURI();
    }
}
