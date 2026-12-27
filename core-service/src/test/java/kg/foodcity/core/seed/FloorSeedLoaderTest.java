package kg.foodcity.core.seed;

import static org.assertj.core.api.Assertions.assertThat;

import kg.foodcity.core.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** DEMO-этажи (профиль demo-seed): 3 зала, 2 этаж — 78 столов и 282 места со слов владельца, все столы DEMO. */
@SpringBootTest(properties = "app.seed.dir=../seed")
@ActiveProfiles("demo-seed")
@Import(TestcontainersConfiguration.class)
class FloorSeedLoaderTest {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    FloorSeedLoader loader;

    @Test
    void createsDemoFloorsOnceInEmptyDatabase() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM hall", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) || '/' || sum(t.capacity) FROM dining_table t JOIN hall h"
                + " ON h.id = t.hall_id WHERE h.floor = 2", String.class)).isEqualTo("78/282");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dining_table WHERE NOT is_demo", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT qr_token) FROM dining_table", Integer.class)).isEqualTo(102);
        assertThat(jdbc.queryForObject("SELECT max(pos_y) FROM dining_table", Integer.class)).isLessThanOrEqualTo(1000);

        // повторный запуск (рестарт сервиса) ничего не добавляет
        loader.run(null);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dining_table", Integer.class)).isEqualTo(102);
    }
}
