package kg.foodcity.order.delivery;

import kg.foodcity.order.common.error.ConflictException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Пока справочника курьеров нет (BK-09 не влит), назначить курьера нельзя — понятный 409 вместо падения контекста.
 * shortcut: заглушка до слияния BK-09; после него добавить бин {@link CourierDirectory} поверх
 * {@code CourierService.getActiveCourier} и удалить этот класс.
 */
@Configuration
class CourierDirectoryConfig {

    @Bean
    @ConditionalOnMissingBean(CourierDirectory.class)
    CourierDirectory courierDirectoryNotReady() {
        return courierId -> {
            throw new ConflictException("Справочник курьеров ещё не подключён (BK-09)");
        };
    }
}
