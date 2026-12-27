package kg.foodcity.order.chat;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.ws.WsEvent;
import kg.foodcity.order.order.OrderNumberService;
import kg.foodcity.order.setting.SettingKey;
import kg.foodcity.order.setting.SettingService;
import kg.foodcity.order.shift.ShiftService;
import kg.foodcity.order.shift.StaffShift;
import kg.foodcity.order.shift.StaffShiftRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class StaffChatService {
    private final JdbcClient jdbc;
    private final ShiftService shifts;
    private final StaffShiftRepository staff;
    private final OrderNumberService numbers;
    private final SettingService settings;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public StaffChatService(JdbcClient jdbc, ShiftService shifts, StaffShiftRepository staff,
            OrderNumberService numbers, SettingService settings, Clock clock, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.shifts = shifts;
        this.staff = staff;
        this.numbers = numbers;
        this.settings = settings;
        this.clock = clock;
        this.events = events;
    }

    public record Message(long id, long fromUserId, String fromName, Long toUserId, String text,
            OffsetDateTime createdAt) {}
    public record Contact(long userId, String name, String role) {}
    public record Send(Long toUserId, String text) {}

    public List<Contact> contacts(Long me) {
        shifts.requireOnShift(me);
        return jdbc.sql("""
                SELECT user_id, coalesce(nullif(trim(user_name), ''), '№' || user_id) AS name, role
                FROM staff_shift WHERE status = 'ON_SHIFT' AND user_id <> ?
                AND role IN ('WAITER','CASHIER','COOK','VENUE_MANAGER') ORDER BY name, user_id
                """).param(me).query(Contact.class).list();
    }

    public List<Message> history(Long me, Long peer) {
        shifts.requireOnShift(me);
        OffsetDateTime start = numbers.businessDate(OffsetDateTime.now(clock))
                .atTime(settings.getTime(SettingKey.WORKDAY_START)).atZone(clock.getZone()).toOffsetDateTime();
        String audience = peer == null ? "to_user_id IS NULL"
                : "((from_user_id = ? AND to_user_id = ?) OR (from_user_id = ? AND to_user_id = ?))";
        var query = jdbc.sql("SELECT * FROM staff_message WHERE created_at >= ? AND " + audience
                + " ORDER BY created_at, id").param(start);
        if (peer != null) {
            query.params(me, peer, peer, me);
        }
        return query.query(Message.class).list();
    }

    @Transactional
    public Message send(Long me, String name, Send request) {
        shifts.requireOnShift(me);
        String text = request.text() == null ? "" : request.text().strip();
        if (text.isEmpty() || text.codePointCount(0, text.length()) > 1000) {
            throw new BadRequestException("Введите сообщение от 1 до 1000 символов");
        }
        Long peer = request.toUserId();
        if (me.equals(peer)) {
            throw new BadRequestException("Выберите другого сотрудника");
        }
        if (peer != null && staff.findOpen(peer).filter(s -> s.getStatus() == StaffShift.Status.ON_SHIFT).isEmpty()) {
            throw new ConflictException("Адресат не на смене");
        }
        Message message = jdbc.sql("""
                INSERT INTO staff_message (from_user_id, from_name, to_user_id, text, created_at)
                VALUES (?, ?, ?, ?, ?) RETURNING *
                """).params(me, name == null || name.isBlank() ? "№" + me : name, peer, text, OffsetDateTime.now(clock))
                .query(Message.class).single();
        var payload = Map.<String, Object>of("kind", "chat", "id", message.id());
        if (peer == null) {
            events.publishEvent(new WsEvent("/topic/staff-chat", payload));
        } else {
            events.publishEvent(new WsEvent("/topic/staff/" + peer, payload));
            events.publishEvent(new WsEvent("/topic/staff/" + me, payload));
        }
        return message;
    }
}
