package kg.foodcity.order.promo;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Расчёт скидки {@link Promo#discountFor}: деньги BigDecimal, HALF_UP до тыйына (ТЗ §15). */
class PromoTest {

    @Test
    void percentIsRoundedHalfUpToTyiyn() {
        // 33 % от 350.15 = 115.5495 → 115.55
        assertThat(promo(Promo.Type.PERCENT, "33").discountFor(new BigDecimal("350.15")))
                .isEqualTo(new BigDecimal("115.55"));
        // 15 % от 0.10 = 0.015 → 0.02
        assertThat(promo(Promo.Type.PERCENT, "15").discountFor(new BigDecimal("0.10")))
                .isEqualTo(new BigDecimal("0.02"));
        // 10 % от 0.05 = 0.005 → 0.01
        assertThat(promo(Promo.Type.PERCENT, "10").discountFor(new BigDecimal("0.05")))
                .isEqualTo(new BigDecimal("0.01"));
        assertThat(promo(Promo.Type.PERCENT, "33.33").discountFor(new BigDecimal("100.00")))
                .isEqualTo(new BigDecimal("33.33"));
        // 33.33 % от 350.15 = 116.704995 → 116.70
        assertThat(promo(Promo.Type.PERCENT, "33.33").discountFor(new BigDecimal("350.15")))
                .isEqualTo(new BigDecimal("116.70"));
        assertThat(promo(Promo.Type.PERCENT, "100").discountFor(new BigDecimal("940.00")))
                .isEqualTo(new BigDecimal("940.00"));
    }

    @Test
    void fixedIsNotMoreThanBase() {
        assertThat(promo(Promo.Type.FIXED, "100.00").discountFor(new BigDecimal("940.00")))
                .isEqualTo(new BigDecimal("100.00"));
        assertThat(promo(Promo.Type.FIXED, "500.00").discountFor(new BigDecimal("150.00")))
                .isEqualTo(new BigDecimal("150.00"));
    }

    private static Promo promo(Promo.Type type, String value) {
        Promo promo = new Promo();
        promo.apply("X", type, new BigDecimal(value), BigDecimal.ZERO, null, null, null, null, Promo.Scope.ALL,
                null, true);
        return promo;
    }
}
