package kg.foodcity.order.common.error;

import org.springframework.http.HttpStatus;

/** 503: core-service не ответил за 2 с после 1 повтора (ТЗ §8). Заказ не создаётся, кухня и касса работают. */
public class ServiceUnavailableException extends ApiException {

    public ServiceUnavailableException(String detail) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable", detail);
    }
}
