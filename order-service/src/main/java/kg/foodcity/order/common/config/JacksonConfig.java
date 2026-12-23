package kg.foodcity.order.common.config;

import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import java.math.BigDecimal;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Деньги в JSON — строкой {@code "350.00"} (схема {@code Money} в common.yaml): в JavaScript число — двоичная
 * дробь, а строка доезжает до фронта без потери точности. Все {@link BigDecimal} в API order — деньги.
 */
@Configuration
public class JacksonConfig {

    @Bean
    Jackson2ObjectMapperBuilderCustomizer moneyAsString() {
        return builder -> builder.serializerByType(BigDecimal.class, ToStringSerializer.instance);
    }
}
