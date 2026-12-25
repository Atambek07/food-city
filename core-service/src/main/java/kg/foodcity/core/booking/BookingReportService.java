package kg.foodcity.core.booking;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.report.ReportTable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Заполняемость брони по этажам (ТЗ §6.13, AT-14b-analytics): брони, которые держали стол или состоялись
 * (CONFIRMED, SEATED, COMPLETED, NO_SHOW), по дате начала в Бишкеке. Все залы — и без броней (нули).
 * Остальные отчёты — в order-service (данные заказов там).
 */
@Service
@Transactional(readOnly = true)
public class BookingReportService {

    private static final int MAX_DAYS = 366;

    private final NamedParameterJdbcTemplate jdbc;

    public BookingReportService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ReportTable occupancy(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new BadRequestException("Начало периода позже конца");
        }
        if (ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw new BadRequestException("Период не длиннее " + MAX_DAYS + " дней");
        }
        List<List<String>> rows = jdbc.query("""
                select h.floor, h.name_ru, count(r.id) reservations, coalesce(sum(r.guests), 0) guests,
                       round(coalesce(sum(extract(epoch from r.ends_at - r.starts_at)), 0)::numeric / 3600, 1) hours,
                       count(r.id) filter (where r.status = 'NO_SHOW') no_shows
                from hall h
                left join reservation r on r.hall_id = h.id
                     and r.status in ('CONFIRMED', 'SEATED', 'COMPLETED', 'NO_SHOW')
                     and (r.starts_at at time zone 'Asia/Bishkek')::date between :from and :to
                group by h.id, h.floor, h.name_ru order by h.floor""",
                new MapSqlParameterSource().addValue("from", from).addValue("to", to),
                (rs, i) -> List.of(rs.getString("floor"), rs.getString("name_ru"), rs.getString("reservations"),
                        rs.getString("guests"), rs.getBigDecimal("hours").toPlainString(), rs.getString("no_shows")));
        return new ReportTable(List.of("floor", "hall", "reservations", "guests", "hours", "noShows"), rows);
    }
}
