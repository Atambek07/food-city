package kg.foodcity.core.table;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Формат QR-токена из BK-03: 24 случайных байта в base64url без «=» → 32 символа, пригодных для адреса. */
class QrTokenGeneratorTest {

    private final QrTokenGenerator generator = new QrTokenGenerator();

    @Test
    void tokenIs32UrlSafeCharactersWithoutPadding() {
        String token = generator.generate();

        assertThat(token).hasSize(32).matches("[A-Za-z0-9_-]{32}");
    }

    @Test
    void tokensDoNotRepeat() {
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 1_000; i++) {
            tokens.add(generator.generate());
        }

        assertThat(tokens).hasSize(1_000);
    }
}
