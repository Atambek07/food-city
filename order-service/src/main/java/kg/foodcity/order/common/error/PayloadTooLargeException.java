package kg.foodcity.order.common.error;

import org.springframework.http.HttpStatus;

/** 413: тело запроса больше допустимого (например, callback банка больше 8 КБ). */
public class PayloadTooLargeException extends ApiException {

    public PayloadTooLargeException(int maxBytes) {
        super(HttpStatus.PAYLOAD_TOO_LARGE, "payload-too-large", "Тело запроса больше " + maxBytes + " байт");
    }
}
