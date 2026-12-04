package com.sparkz.sparkz.reviews;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewStore {
    private final JdbcClient db;
    public ReviewStore(JdbcClient db) { this.db = db; }

    public Optional<Review> find(long sessionId, UUID author) {
        return db.sql("select * from reviews where session_id=:session and author_uid=:author")
            .param("session", sessionId).param("author", author).query(ReviewStore::map).optional();
    }

    public Review insert(long sessionId, UUID author, UUID target, int score, String type, String comments) {
        var keys = new GeneratedKeyHolder();
        db.sql("""
            insert into reviews(session_id, author_uid, target_uid, score, review_type, comments)
            values (:session, :author, :target, :score, :type, :comments)
            """).param("session", sessionId).param("author", author).param("target", target)
            .param("score", score).param("type", type).param("comments", comments, java.sql.Types.VARCHAR)
            .update(keys, "review_id");
        return db.sql("select * from reviews where review_id=:id").param("id", keys.getKey().longValue())
            .query(ReviewStore::map).single();
    }

    private static Review map(ResultSet rs, int row) throws SQLException {
        return new Review(rs.getLong("review_id"), rs.getLong("session_id"),
            rs.getObject("author_uid", UUID.class), rs.getObject("target_uid", UUID.class),
            rs.getInt("score"), rs.getString("review_type"), rs.getString("comments"),
            rs.getTimestamp("created_at").toInstant());
    }
}
