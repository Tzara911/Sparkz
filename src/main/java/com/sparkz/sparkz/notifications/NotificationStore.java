package com.sparkz.sparkz.notifications;

import com.sparkz.sparkz.matching.MatchStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL for the existing Supabase {@code notifications} table. */
@Repository
public class NotificationStore {
    private final JdbcClient db;
    public NotificationStore(JdbcClient db) { this.db = db; }

    /** Exactly one of matchRequestId / learningSessionId is set (valid_notification_reference). */
    public int insert(UUID recipient, String eventType, String message, Long matchRequestId, Long learningSessionId,
                      UUID eventKey, Instant now) {
        return db.sql("""
            insert into notifications(recipient_id, event_type, message, match_request_id, learning_session_id,
                                      is_read, created_at, event_key)
            values (:recipient, :type, :message, :request, :session, false, :now, :key)
            """).param("recipient", recipient).param("type", eventType).param("message", message)
            .param("request", matchRequestId, Types.BIGINT).param("session", learningSessionId, Types.BIGINT)
            .param("now", Timestamp.from(now)).param("key", eventKey).update();
    }

    public List<Notification> list(UUID recipient, int limit) {
        return db.sql("""
            select n.notification_id, n.event_type, n.message, n.is_read, n.created_at,
                   n.match_request_id, r.status as request_status, r.receiver_id,
                   n.learning_session_id, s.status as session_status, s.proposed_by, s.scheduled_start
            from notifications n
            left join match_requests r on r.request_id = n.match_request_id
            left join learning_sessions s on s.session_id = n.learning_session_id
            where n.recipient_id = :recipient
            order by n.created_at desc, n.notification_id desc
            limit :limit
            """).param("recipient", recipient).param("limit", limit)
            .query((rs, row) -> map(rs, recipient)).list();
    }

    private static Notification map(ResultSet rs, UUID recipient) throws SQLException {
        Long requestId = nullableLong(rs, "match_request_id"), sessionId = nullableLong(rs, "learning_session_id");
        String status = null, direction = null;
        boolean canRespond = false;
        Instant sessionStart = null;
        if (rs.getString("request_status") != null) {
            MatchStatus match = MatchStatus.fromDatabaseValue(rs.getString("request_status"));
            boolean incoming = recipient.equals(rs.getObject("receiver_id", UUID.class));
            status = match.name();
            direction = incoming ? "incoming" : "outgoing";
            canRespond = match == MatchStatus.Pending && incoming;
        } else if (rs.getString("session_status") != null) {
            String stored = rs.getString("session_status");
            // A proposal is "incoming" for whoever did not propose it; only they can accept/decline.
            boolean incoming = !recipient.equals(rs.getObject("proposed_by", UUID.class));
            status = Character.toUpperCase(stored.charAt(0)) + stored.substring(1);
            direction = incoming ? "incoming" : "outgoing";
            canRespond = "pending".equals(stored) && incoming;
            sessionStart = rs.getTimestamp("scheduled_start").toInstant();
        }
        return new Notification(rs.getLong("notification_id"), rs.getString("event_type"), rs.getString("message"),
            rs.getBoolean("is_read"), rs.getTimestamp("created_at").toInstant(), requestId, sessionId,
            status, direction, canRespond, sessionStart);
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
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

    /** Marks every unread entry about one learning session as read for one user. */
    public int markSessionRead(UUID recipient, long learningSessionId) {
        return db.sql("""
            update notifications set is_read = true
            where recipient_id = :recipient and learning_session_id = :session and is_read = false
            """).param("recipient", recipient).param("session", learningSessionId).update();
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

    /** The skill of the match a learning session was scheduled from. */
    public Optional<String> sessionSkillName(long learningSessionId) {
        return db.sql("""
            select k.skill_name from learning_sessions s
            join match_requests r on r.request_id = s.match_request_id
            join skills k on k.skill_id = r.skill_id
            where s.session_id = :session
            """).param("session", learningSessionId).query(String.class).optional();
    }
}
