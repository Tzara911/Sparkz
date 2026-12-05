package com.sparkz.sparkz.matching;

import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class MatchStore {
    private final JdbcClient db;
    public MatchStore(JdbcClient db) { this.db = db; }

    public record Profile(UUID userId, String accountStatus, boolean onboarded, String school,
                          Double minStudentRating) {}

    // Lock in a stable order, including opposite-direction sends. Locks live until transaction commit.
    public List<Profile> lockProfiles(UUID a, UUID b) {
        return db.sql("""
            select user_id, account_status, onboarding_completed, school_name, min_student_rating from profiles
            where user_id in (:a, :b) order by user_id for update
            """).param("a", a).param("b", b).query((rs, row) -> new Profile(
                rs.getObject("user_id", UUID.class), rs.getString("account_status"),
                rs.getBoolean("onboarding_completed"), rs.getString("school_name"),
                (Double) rs.getObject("min_student_rating"))).list();
    }

    /** On a two-way skill exchange the original receiver is the request-stage teacher. */
    public Optional<UUID> requestTeacher(UUID sender, UUID receiver, long skill) {
        return db.sql("""
            select t.user_id from user_skills t join user_skills l on t.skill_id = l.skill_id
            where t.skill_id = :skill and t.skill_type = 'teach' and l.skill_type = 'learn'
              and ((t.user_id = :sender and l.user_id = :receiver)
                or (t.user_id = :receiver and l.user_id = :sender))
            order by case when t.user_id = :receiver then 0 else 1 end
            fetch first 1 row only
            """).param("sender", sender).param("receiver", receiver).param("skill", skill)
            .query(UUID.class).optional();
    }

    public boolean blocked(UUID a, UUID b) {
        return db.sql("""
            select count(*) from blocked_users where
            (blocker_id = :a and blocked_id = :b) or (blocker_id = :b and blocked_id = :a)
            """).param("a", a).param("b", b).query(Long.class).single() > 0;
    }

    public boolean hasActive(UUID a, UUID b) {
        return db.sql("""
            select count(*) from match_requests
            where ((sender_id = :a and receiver_id = :b) or (sender_id = :b and receiver_id = :a))
              and status in ('pending', 'accepted')
            """).param("a", a).param("b", b).query(Long.class).single() > 0;
    }

    public Optional<MatchRequest> find(long id) {
        return db.sql("select * from match_requests where request_id = :id").param("id", id)
            .query(MatchStore::map).optional();
    }

    public List<MatchRequest> list(UUID user, boolean incoming) {
        return db.sql("select * from match_requests where " + (incoming ? "receiver_id" : "sender_id")
                + " = :user order by created_at desc, request_id")
            .param("user", user).query(MatchStore::map).list();
    }

    /** Pending requests this user sent or received, locked for update. */
    public List<MatchRequest> pendingFor(UUID user) {
        return db.sql("""
            select * from match_requests where (sender_id = :user or receiver_id = :user) and status = 'pending'
            order by request_id for update
            """).param("user", user).query(MatchStore::map).list();
    }

    /** Locks every given profile in user-id order, the same order lockProfiles uses for two. Returns those found. */
    public List<UUID> lockProfiles(Collection<UUID> users) {
        if (users.isEmpty()) return List.of();
        return db.sql("select user_id from profiles where user_id in (:users) order by user_id for update")
            .param("users", users).query(UUID.class).list();
    }

    public MatchRequest insert(UUID sender, UUID receiver, long skill, java.time.Instant now) {
        org.springframework.jdbc.support.GeneratedKeyHolder keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
        db.sql("""
            insert into match_requests(sender_id, receiver_id, skill_id, status, created_at, status_updated_at)
            values (:sender, :receiver, :skill, 'pending', :now, :now)
            """).param("sender", sender).param("receiver", receiver).param("skill", skill)
            .param("now", java.sql.Timestamp.from(now)).update(keys, "request_id");
        return new MatchRequest(java.util.Objects.requireNonNull(keys.getKey()).longValue(),
            sender, receiver, skill, MatchStatus.Pending, now, now);
    }

    public int transition(long id, MatchStatus status, java.time.Instant now) {
        return db.sql("""
            update match_requests set status = :status, status_updated_at = :now
            where request_id = :id and status = 'pending'
            """).param("id", id).param("status", status.databaseValue())
            .param("now", java.sql.Timestamp.from(now)).update();
    }

    private static MatchRequest map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new MatchRequest(rs.getLong("request_id"), rs.getObject("sender_id", UUID.class),
            rs.getObject("receiver_id", UUID.class), rs.getLong("skill_id"), MatchStatus.fromDatabaseValue(rs.getString("status")),
            rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("status_updated_at").toInstant());
    }
}
