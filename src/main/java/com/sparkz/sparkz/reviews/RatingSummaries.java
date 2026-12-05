package com.sparkz.sparkz.reviews;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Role-specific review evidence for discovery, request eligibility and future ranking. */
@Repository
public class RatingSummaries {
    public record Rating(Double average, long count) {}
    public record Roles(Rating teacher, Rating student) {}
    private static final Rating UNRATED = new Rating(null, 0);
    private static final Roles NO_REVIEWS = new Roles(UNRATED, UNRATED);
    private final JdbcClient db;

    public RatingSummaries(JdbcClient db) { this.db = db; }

    /** Includes every requested user, even when only one role or neither role has reviews. */
    public Map<UUID, Roles> forUsers(Collection<UUID> ids) {
        Map<UUID, Roles> result = new HashMap<>();
        if (ids.isEmpty()) return result;
        ids.forEach(id -> result.put(id, NO_REVIEWS));
        db.sql("""
            select target_uid, review_type, avg(score) as average, count(*) as review_count
            from reviews where target_uid in (:ids) group by target_uid, review_type
            """).param("ids", ids).query(rs -> {
                UUID id = rs.getObject("target_uid", UUID.class);
                var rating = new Rating(rs.getDouble("average"), rs.getLong("review_count"));
                Roles roles = result.get(id);
                result.put(id, "teacher".equals(rs.getString("review_type"))
                    ? new Roles(rating, roles.student()) : new Roles(roles.teacher(), rating));
            });
        return result;
    }
}
