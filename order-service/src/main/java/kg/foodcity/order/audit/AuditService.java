package kg.foodcity.order.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Журнал действий сотрудников (ТЗ v1.0 §6.9, §14). Пишет в транзакции вызывающего метода: действие откатилось —
 * откатилась и запись. Автор — subject JWT текущего запроса (без запроса, например в планировщике, — null).
 * В details не кладём пароли, токены и полные телефоны.
 */
@Service
public class AuditService {

    static final int MAX_LIMIT = 200;

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public AuditService(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public record Entry(long id, String actorId, String action, String entity, String entityId, JsonNode details,
            OffsetDateTime createdAt) {
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String action, String entity, Object entityId, Map<String, ?> details) {
        jdbc.update("INSERT INTO audit_log (actor_id, action, entity, entity_id, details) VALUES (?, ?, ?, ?, ?::jsonb)",
                currentActor(), action, entity, entityId == null ? null : entityId.toString(), json(details));
    }

    /** Свежие сверху; фильтры необязательны. */
    @Transactional(readOnly = true)
    public List<Entry> find(String entity, String entityId, String actorId, int limit) {
        StringBuilder sql = new StringBuilder(
                "SELECT id, actor_id, action, entity, entity_id, details::text, created_at FROM audit_log WHERE true");
        List<Object> args = new ArrayList<>();
        if (entity != null && !entity.isBlank()) {
            sql.append(" AND entity = ?");
            args.add(entity);
        }
        if (entityId != null && !entityId.isBlank()) {
            sql.append(" AND entity_id = ?");
            args.add(entityId);
        }
        if (actorId != null && !actorId.isBlank()) {
            sql.append(" AND actor_id = ?");
            args.add(actorId);
        }
        sql.append(" ORDER BY created_at DESC, id DESC LIMIT ?");
        args.add(Math.clamp(limit, 1, MAX_LIMIT));
        return jdbc.query(sql.toString(), (rs, i) -> new Entry(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), parse(rs.getString(6)), rs.getObject(7, OffsetDateTime.class)),
                args.toArray());
    }

    private static String currentActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof JwtAuthenticationToken jwt ? jwt.getToken().getSubject() : null;
    }

    private String json(Map<String, ?> details) {
        if (details == null || details.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(details);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось записать details журнала", e);
        }
    }

    private JsonNode parse(String json) {
        if (json == null) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Испорчена запись журнала", e);
        }
    }
}
