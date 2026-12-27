package kg.foodcity.order.report;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import kg.foodcity.order.common.error.BadRequestException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Отчёты админа (ТЗ §6.13, AT-14b-analytics). Период — рабочие дни заказа {@code business_date} включительно,
 * не длиннее 366 дней. Выручка — сумма неотменённых подзаказов оплаченных заказов (по блюдам: без доставки,
 * скидок и баллов). Названия точек и блюд — снимок на русском из заказа. Заполняемость брони — отчёт core.
 */
@Service
@Transactional(readOnly = true)
public class ReportService {

    public enum Report { REVENUE, AVERAGE_CHECK, TOP_DISHES, COOKING_TIME, HOURLY_LOAD, PAYMENTS }

    public enum GroupBy { DAY, VENUE, TYPE, SOURCE }

    /** Отчёт по оплатам (R4: ТЗ §6.7 «по способам оплаты, по кассирам»). */
    public enum PaymentsBy { METHOD, STAFF }

    private static final int MAX_DAYS = 366;
    private static final int TOP_LIMIT = 20;
    private static final String PAID = """
            from orders o join venue_order v on v.order_id = o.id
            where o.payment_status = 'PAID' and v.status <> 'CANCELLED'
              and o.business_date between :from and :to
              and (cast(:venue as bigint) is null or v.venue_id = :venue)""";

    private final NamedParameterJdbcTemplate jdbc;

    public ReportService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ReportTable build(String name, LocalDate from, LocalDate to, String groupBy) {
        return build(name, from, to, groupBy, null);
    }

    /**
     * {@code venueId} — отчёт одной точки (менеджер, ТЗ §4 «отчёт по точке», AT-13b): учитываются только её подзаказы;
     * null — весь фуд-холл (админ).
     */
    public ReportTable build(String name, LocalDate from, LocalDate to, String groupBy, Long venueId) {
        if (from.isAfter(to)) {
            throw new BadRequestException("Начало периода позже конца");
        }
        if (ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw new BadRequestException("Период не длиннее " + MAX_DAYS + " дней");
        }
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("from", from).addValue("to", to)
                .addValue("venue", venueId, java.sql.Types.BIGINT);
        return switch (parse(name)) {
            case REVENUE -> revenue(p, groupBy == null ? GroupBy.DAY : parse(GroupBy.class, groupBy, "Группировка"));
            case AVERAGE_CHECK -> averageCheck(p);
            case TOP_DISHES -> topDishes(p);
            case COOKING_TIME -> cookingTime(p);
            case HOURLY_LOAD -> hourlyLoad(p);
            case PAYMENTS -> payments(p, venueId, groupBy == null ? PaymentsBy.METHOD
                    : parse(PaymentsBy.class, groupBy, "Группировка"));
        };
    }

    private ReportTable revenue(MapSqlParameterSource p, GroupBy groupBy) {
        String key = switch (groupBy) {
            case DAY -> "o.business_date::text";
            case VENUE -> "v.venue_name_ru";
            case TYPE -> "o.type";
            case SOURCE -> "o.source";
        };
        // по дням — хронологически, по точкам и типам — самые доходные сверху
        String order = groupBy == GroupBy.DAY ? "k" : "revenue desc, k";
        List<List<String>> rows = jdbc.query("select " + key + " k, count(distinct o.id) orders, sum(v.subtotal) revenue "
                + PAID + "\n group by k order by " + order, p, (rs, i) -> List.of(rs.getString("k"),
                rs.getString("orders"), money(rs.getBigDecimal("revenue"))));
        return new ReportTable(List.of(groupBy.name().toLowerCase(), "orders", "revenue").stream()
                .map(c -> c.equals("day") ? "date" : c).toList(), rows);
    }

    /**
     * Оплаты по способу или по сотруднику, отметившему оплату (кассир, официант; онлайн — {@code online}).
     * Платёж относится к рабочему дню заказа, как остальные отчёты; депозиты брони не входят. Имя сотрудника —
     * из его кассовой смены, иначе {@code №id}. Платёж не делится по точкам — только для всего фуд-холла.
     */
    private ReportTable payments(MapSqlParameterSource p, Long venueId, PaymentsBy by) {
        if (venueId != null) {
            throw new BadRequestException("Отчёт по оплатам — только для всего фуд-холла");
        }
        String key = by == PaymentsBy.METHOD ? "p.method" : """
                coalesce((select s.cashier_name from cash_shift s
                          where s.cashier_id::text = p.paid_by and s.cashier_name is not null
                          order by s.opened_at desc limit 1),
                         case when p.paid_by is null then 'online' else '№' || p.paid_by end)""";
        List<List<String>> rows = new ArrayList<>();
        long count = 0;
        BigDecimal amount = BigDecimal.ZERO;
        BigDecimal refunded = BigDecimal.ZERO;
        for (Map<String, Object> r : jdbc.queryForList("select " + key + " k, count(*) payments, "
                + "sum(p.amount) amount, sum(p.refunded_amount) refunded "
                + "from payment p join orders o on o.id = p.order_id "
                + "where p.status in ('PAID', 'REFUNDED') and o.business_date between :from and :to "
                + "group by k order by sum(p.amount - p.refunded_amount) desc, k", p)) {
            long n = ((Number) r.get("payments")).longValue();
            BigDecimal a = (BigDecimal) r.get("amount");
            BigDecimal ref = (BigDecimal) r.get("refunded");
            rows.add(List.of((String) r.get("k"), String.valueOf(n), money(a), money(ref), money(a.subtract(ref))));
            count += n;
            amount = amount.add(a);
            refunded = refunded.add(ref);
        }
        rows.add(List.of("total", String.valueOf(count), money(amount), money(refunded), money(amount.subtract(refunded))));
        return new ReportTable(List.of(by == PaymentsBy.METHOD ? "method" : "staff", "payments", "amount", "refunded",
                "net"), rows);
    }

    private ReportTable averageCheck(MapSqlParameterSource p) {
        List<List<String>> rows = new ArrayList<>();
        long totalOrders = 0;
        BigDecimal totalRevenue = BigDecimal.ZERO;
        for (Map<String, Object> r : jdbc.queryForList("select o.business_date::text k, count(distinct o.id) orders, "
                + "sum(v.subtotal) revenue " + PAID + "\n group by k order by k", p)) {
            long orders = ((Number) r.get("orders")).longValue();
            BigDecimal revenue = (BigDecimal) r.get("revenue");
            rows.add(List.of((String) r.get("k"), String.valueOf(orders), money(revenue), money(avg(revenue, orders))));
            totalOrders += orders;
            totalRevenue = totalRevenue.add(revenue);
        }
        rows.add(List.of("total", String.valueOf(totalOrders), money(totalRevenue), money(avg(totalRevenue, totalOrders))));
        return new ReportTable(List.of("date", "orders", "revenue", "averageCheck"), rows);
    }

    private ReportTable topDishes(MapSqlParameterSource p) {
        List<List<String>> rows = jdbc.query("""
                select max(i.name_ru) dish, v.venue_name_ru venue, sum(i.qty) qty, sum(i.line_total) revenue
                """ + PAID.replace("where", "join order_item i on i.venue_order_id = v.id where") + " " + """
                group by i.dish_id, v.venue_name_ru order by qty desc, revenue desc""" + " limit " + TOP_LIMIT, p,
                (rs, i) -> List.of(rs.getString("dish"), rs.getString("venue"), rs.getString("qty"),
                        money(rs.getBigDecimal("revenue"))));
        return new ReportTable(List.of("dish", "venue", "qty", "revenue"), rows);
    }

    /** От «принял» до «готово» у повара; оплата не важна — это скорость кухни. */
    private ReportTable cookingTime(MapSqlParameterSource p) {
        List<List<String>> rows = jdbc.query("""
                select v.venue_name_ru venue, count(*) orders,
                       round(avg(extract(epoch from v.ready_at - v.accepted_at) / 60)::numeric, 1) avg_min,
                       round(max(extract(epoch from v.ready_at - v.accepted_at) / 60)::numeric) max_min
                from orders o join venue_order v on v.order_id = o.id
                where v.status <> 'CANCELLED' and v.accepted_at is not null and v.ready_at is not null
                  and o.business_date between :from and :to
                  and (cast(:venue as bigint) is null or v.venue_id = :venue)
                group by v.venue_name_ru order by v.venue_name_ru""", p,
                (rs, i) -> List.of(rs.getString("venue"), rs.getString("orders"),
                        rs.getBigDecimal("avg_min").toPlainString(), rs.getBigDecimal("max_min").toPlainString()));
        return new ReportTable(List.of("venue", "orders", "avgMinutes", "maxMinutes"), rows);
    }

    /** Все созданные и не отменённые заказы (и неоплаченные — это тоже нагрузка), час по Бишкеку, все 24 часа. */
    private ReportTable hourlyLoad(MapSqlParameterSource p) {
        long[] counts = new long[24];
        jdbc.query("""
                select extract(hour from o.created_at at time zone 'Asia/Bishkek')::int h, count(*) n from orders o
                where o.status <> 'CANCELLED' and o.business_date between :from and :to
                  and (cast(:venue as bigint) is null or exists (
                    select 1 from venue_order v where v.order_id = o.id and v.venue_id = :venue and v.status <> 'CANCELLED'))
                group by h""", p,
                rs -> {
                    counts[rs.getInt("h")] = rs.getLong("n");
                });
        List<List<String>> rows = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            rows.add(List.of(String.valueOf(h), String.valueOf(counts[h])));
        }
        return new ReportTable(List.of("hour", "orders"), rows);
    }

    private static Report parse(String name) {
        return parse(Report.class, name, "Отчёт");
    }

    /** {@code top-dishes} → {@code TOP_DISHES}; неизвестное значение → 400. */
    private static <E extends Enum<E>> E parse(Class<E> type, String value, String what) {
        try {
            return Enum.valueOf(type, value.toUpperCase().replace('-', '_'));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(what + ": неизвестное значение " + value);
        }
    }

    private static BigDecimal avg(BigDecimal revenue, long orders) {
        return orders == 0 ? BigDecimal.ZERO : revenue.divide(BigDecimal.valueOf(orders), 2, RoundingMode.HALF_UP);
    }

    private static String money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
