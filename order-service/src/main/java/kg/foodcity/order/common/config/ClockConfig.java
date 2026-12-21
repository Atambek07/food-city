package kg.foodcity.order.common.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Часы приложения: всё время — Asia/Bishkek (ТЗ §15). В тестах вместо них подставляют Clock.fixed(...). */
@Configuration
public class ClockConfig {

    @Bean
    Clock clock() {
        return Clock.system(ZoneId.of("Asia/Bishkek"));
    }
}
