package kg.foodcity.core.common.error;

import org.springframework.http.HttpStatus;

/** 401: неверный логин или пароль, отключённый аккаунт, негодный refresh-токен. */
public class UnauthorizedException extends ApiException {

    public UnauthorizedException(String detail) {
        super(HttpStatus.UNAUTHORIZED, "unauthorized", detail);
    }
}
