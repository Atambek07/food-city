package kg.foodcity.order.common.error;

import org.springframework.http.HttpStatus;

/**
 * Ошибка, которую видит пользователь API. Сервис бросает наследника, {@link GlobalExceptionHandler}
 * превращает его в ProblemDetail с нужным HTTP-кодом. Так в контроллерах нет try/catch.
 */
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    protected ApiException(HttpStatus status, String code, String detail) {
        super(detail);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    /** Код ошибки для поля {@code type}: {@code /problems/<code>}. */
    public String getCode() {
        return code;
    }
}
