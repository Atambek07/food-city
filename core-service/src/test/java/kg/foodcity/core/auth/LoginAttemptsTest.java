package kg.foodcity.core.auth;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import kg.foodcity.core.common.error.TooManyRequestsException;
import org.junit.jupiter.api.Test;

/** 10 неверных паролей к номеру — вход закрыт на 15 минут; успешный вход сбрасывает счётчик. */
class LoginAttemptsTest {

    private Instant now = Instant.parse("2026-12-29T10:00:00Z");
    private final LoginAttempts attempts = new LoginAttempts(new Clock() {
        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    });

    @Test
    void locksPhoneAfterTenFailuresForFifteenMinutes() {
        for (int i = 0; i < 9; i++) {
            attempts.failed("+996700000001");
        }
        assertThatCode(() -> attempts.checkAllowed("+996700000001")).doesNotThrowAnyException();
        attempts.failed("+996700000001");
        assertThatThrownBy(() -> attempts.checkAllowed("+996700000001")).isInstanceOf(TooManyRequestsException.class);
        // другой номер не задет
        assertThatCode(() -> attempts.checkAllowed("+996700000002")).doesNotThrowAnyException();
        now = now.plus(LoginAttempts.LOCK);
        assertThatCode(() -> attempts.checkAllowed("+996700000001")).doesNotThrowAnyException();
    }

    @Test
    void successResetsCounter() {
        for (int i = 0; i < 9; i++) {
            attempts.failed("+996700000001");
        }
        attempts.succeeded("+996700000001");
        attempts.failed("+996700000001");
        assertThatCode(() -> attempts.checkAllowed("+996700000001")).doesNotThrowAnyException();
    }
}
