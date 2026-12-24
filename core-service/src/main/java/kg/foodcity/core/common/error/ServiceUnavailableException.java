package kg.foodcity.core.common.error;

import org.springframework.http.HttpStatus;

/** 503: второй сервис (order-service) не ответил или ответил ошибкой; повторить позже. */
public class ServiceUnavailableException extends ApiException {

    public ServiceUnavailableException(String detail) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable", detail);
    }
}
