package com.sparkz.sparkz.notifications;

import com.sparkz.sparkz.matching.MatchStatus;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL for the existing Supabase {@code notifications} table. */
@Repository
public class NotificationStore {
    private final JdbcClient db;
    public NotificationStore(JdbcClient db) { this.db = db; }

    public int insert(UUID recipient, String eventType, String message, Long matchRequestId, UUID eventKey, Instant now) {
        return db.sql("""
            insert into notifications(recipient_id, event_type, message, match_request_id, is_read, created_at, event_key)
            values (:recipient, :type, :message, :request, false, :now, :key)
            """).param("recipient", recipient).param("type", eventType).param("message", message)
            .param("request", matchRequestId).param("now", Timestamp.from(now)).param("key", eventKey).update();
    }

    public List<Notification> list(UUID recipient, int limit) {
        return db.sql("""
            select n.notification_id, n.event_type, n.message, n.is_read, n.created_at, n.match_request_id,
                   r.status, r.receiver_id
            from notifications n left join match_requests r on r.request_id = n.match_request_id
            where n.recipient_id = :recipient
            order by n.created_at desc, n.notification_id desc
            limit :limit
            """).param("recipient", recipient).param("limit", limit).query((rs, row) -> {
                long request = rs.getLong("match_request_id");
                Long requestId = rs.wasNull() ? null : request;
                String stored = rs.getString("status");
                MatchStatus status = stored == null ? null : MatchStatus.fromDatabaseValue(stored);
                boolean incoming = recipient.equals(rs.getObject("receiver_id", UUID.class));
                String direction = status == null ? null : incoming ? "incoming" : "outgoing";
                return new Notification(rs.getLong("notification_id"), rs.getString("event_type"),
                    rs.getString("message"), rs.getBoolean("is_read"), rs.getTimestamp("created_at").toInstant(),
                    requestId, status == null ? null : status.name(), direction,
                    status == MatchStatus.Pending && incoming);
            }).list();
    }

    public long unreadCount(UUID recipient) {
        return db.sql("select count(*) from notifications where recipient_id = :recipient and is_read = false")
            .param("recipient", recipient).query(Long.class).single();
    }

    public boolean exists(UUID recipient, long id) {
        return db.sql("select count(*) from notifications where notification_id = :id and recipient_id = :recipient")
            .param("id", id).param("recipient", recipient).query(Long.class).single() > 0;
    }

    public int markRead(UUID recipient, long id) {
        return db.sql("update notifications set is_read = true where notification_id = :id and recipient_id = :recipient and is_read = false")
            .param("id", id).param("recipient", recipient).update();
    }

    public int markAllRead(UUID recipient) {
        return db.sql("update notifications set is_read = true where recipient_id = :recipient and is_read = false")
            .param("recipient", recipient).update();
    }

    /** Marks every unread entry about one match request as read for one user. */
    public int markRequestRead(UUID recipient, long matchRequestId) {
        return db.sql("""
            update notifications set is_read = true
            where recipient_id = :recipient and match_request_id = :request and is_read = false
            """).param("recipient", recipient).param("request", matchRequestId).update();
    }

    /** Public display name at the time of the event; never the email or UUID. */
    public Optional<String> displayName(UUID user) {
        return db.sql("""
            select coalesce(nullif(trim(username), ''), nullif(trim(first_name), ''))
            from profiles where user_id = :user
            """).param("user", user).query(String.class).optional();
    }

    public Optional<String> skillName(long skill) {
        return db.sql("select skill_name from skills where skill_id = :skill")
            .param("skill", skill).query(String.class).optional();
    }
}
