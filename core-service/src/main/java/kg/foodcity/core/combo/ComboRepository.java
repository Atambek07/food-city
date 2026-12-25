package kg.foodcity.core.combo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import kg.foodcity.core.combo.dto.ComboRequest;
import kg.foodcity.core.combo.dto.ComboResponse;
import kg.foodcity.core.common.i18n.LocalizedText;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

/**
 * Таблицы {@code combo}, {@code combo_slot}, {@code combo_slot_dish} (V52). Комбо читается целиком тремя запросами
 * при любом числе комбо: комбо → их слоты → блюда слотов. Слоты при изменении заменяются целиком (как в контракте).
 */
@Repository
public class ComboRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ComboRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Комбо точки по id (порядок создания). */
    public List<ComboResponse> findByVenue(Long venueId) {
        return withSlots(jdbc.query("SELECT * FROM combo WHERE venue_id = :venue ORDER BY id",
                Map.of("venue", venueId), ComboRepository::combo));
    }

    public List<ComboResponse> findAllById(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return withSlots(jdbc.query("SELECT * FROM combo WHERE id IN (:ids) ORDER BY id", Map.of("ids", ids),
                ComboRepository::combo));
    }

    public Optional<ComboResponse> findById(Long id) {
        return findAllById(List.of(id)).stream().findFirst();
    }

    public Long insert(Long venueId, ComboRequest request) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update("""
                INSERT INTO combo (venue_id, name_kg, name_ru, price, active_from, active_to, image_url)
                VALUES (:venue, :kg, :ru, :price, :from, :to, :image)""",
                fields(request).addValue("venue", venueId), key, new String[] {"id"});
        Long id = key.getKey().longValue();
        insertSlots(id, request.slots());
        return id;
    }

    public void update(Long id, ComboRequest request) {
        jdbc.update("""
                UPDATE combo SET name_kg = :kg, name_ru = :ru, price = :price, active_from = :from,
                       active_to = :to, image_url = :image
                WHERE id = :id""", fields(request).addValue("id", id));
        // блюда слотов удалит каскад
        jdbc.update("DELETE FROM combo_slot WHERE combo_id = :id", Map.of("id", id));
        insertSlots(id, request.slots());
    }

    public void delete(Long id) {
        jdbc.update("DELETE FROM combo WHERE id = :id", Map.of("id", id));
    }

    /** Сколько блюд из {@code dishIds} принадлежит точке — для проверки «только блюда своей точки». */
    public int countDishesOfVenue(Set<Long> dishIds, Long venueId) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM dish WHERE id IN (:ids) AND venue_id = :venue",
                Map.of("ids", dishIds, "venue", venueId), Integer.class);
        return count == null ? 0 : count;
    }

    private void insertSlots(Long comboId, List<ComboRequest.Slot> slots) {
        for (ComboRequest.Slot slot : slots) {
            GeneratedKeyHolder key = new GeneratedKeyHolder();
            jdbc.update("""
                    INSERT INTO combo_slot (combo_id, name_kg, name_ru, sort_order)
                    VALUES (:combo, :kg, :ru, :sort)""",
                    new MapSqlParameterSource("combo", comboId).addValue("kg", slot.name().kg())
                            .addValue("ru", slot.name().ru()).addValue("sort", slot.sortOrder()),
                    key, new String[] {"id"});
            long slotId = key.getKey().longValue();
            for (Long dishId : slot.dishIds().stream().distinct().toList()) {
                jdbc.update("INSERT INTO combo_slot_dish (slot_id, dish_id) VALUES (:slot, :dish)",
                        Map.of("slot", slotId, "dish", dishId));
            }
        }
    }

    private static MapSqlParameterSource fields(ComboRequest request) {
        return new MapSqlParameterSource("kg", request.name().kg())
                .addValue("ru", request.name().ru())
                .addValue("price", request.price())
                .addValue("from", request.activeFrom())
                .addValue("to", request.activeTo())
                .addValue("image", request.imageUrl());
    }

    /** Слоты (sort_order, id) с блюдами (по id) для списка комбо. */
    private List<ComboResponse> withSlots(List<ComboResponse> combos) {
        if (combos.isEmpty()) {
            return combos;
        }
        Map<Long, List<ComboResponse.Slot>> slotsByCombo = new LinkedHashMap<>();
        List<Long> comboIds = combos.stream().map(ComboResponse::id).toList();
        Map<Long, Long> comboOfSlot = new LinkedHashMap<>();
        jdbc.query("SELECT * FROM combo_slot WHERE combo_id IN (:ids) ORDER BY sort_order, id", Map.of("ids", comboIds),
                rs -> {
                    long slotId = rs.getLong("id");
                    long comboId = rs.getLong("combo_id");
                    comboOfSlot.put(slotId, comboId);
                    slotsByCombo.computeIfAbsent(comboId, c -> new ArrayList<>()).add(new ComboResponse.Slot(slotId,
                            new LocalizedText(rs.getString("name_kg"), rs.getString("name_ru")),
                            rs.getInt("sort_order"), List.of()));
                });
        Map<Long, List<Long>> dishesBySlot = comboOfSlot.isEmpty() ? Map.of() : jdbc.query(
                "SELECT slot_id, dish_id FROM combo_slot_dish WHERE slot_id IN (:ids) ORDER BY dish_id",
                Map.of("ids", comboOfSlot.keySet()),
                (rs, n) -> Map.entry(rs.getLong("slot_id"), rs.getLong("dish_id")))
                .stream().collect(Collectors.groupingBy(Map.Entry::getKey, LinkedHashMap::new,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
        return combos.stream()
                .map(combo -> combo.withSlots(slotsByCombo.getOrDefault(combo.id(), List.of()).stream()
                        .map(slot -> slot.withDishIds(dishesBySlot.getOrDefault(slot.id(), List.of())))
                        .toList()))
                .toList();
    }

    private static ComboResponse combo(ResultSet rs, int row) throws SQLException {
        return new ComboResponse(rs.getLong("id"), rs.getLong("venue_id"),
                new LocalizedText(rs.getString("name_kg"), rs.getString("name_ru")), rs.getBigDecimal("price"),
                time(rs.getTime("active_from")), time(rs.getTime("active_to")), rs.getString("image_url"), List.of());
    }

    private static LocalTime time(Time time) {
        return time == null ? null : time.toLocalTime();
    }
}
