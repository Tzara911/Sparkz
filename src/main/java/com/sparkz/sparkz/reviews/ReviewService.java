package com.sparkz.sparkz.reviews;

import com.sparkz.sparkz.sessions.LearningSession;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ReviewService {
    public record Status(boolean eligible, Review review) {}
    private final JdbcClient db;
    private final ReviewStore store;
    public ReviewService(JdbcClient db, ReviewStore store) { this.db = db; this.store = store; }

    @Transactional(readOnly = true)
    public Status status(UUID actor, long sessionId) {
        LearningSession session = participantSession(actor, sessionId, false);
        Review existing = store.find(sessionId, actor).orElse(null);
        boolean eligible = session.status().value().equals("accepted")
            && !session.scheduledEnd().isAfter(java.time.Instant.now()) && existing == null
            && session.teacherId() != null && session.learnerId() != null; // Nobody to rate once they deleted their account.
        return new Status(eligible, existing);
    }

    @Transactional
    public Review rate(UUID actor, long sessionId, int score, String comments) {
        LearningSession session = participantSession(actor, sessionId, true);
        if (!session.status().value().equals("accepted"))
            throw error(HttpStatus.CONFLICT, "Only accepted sessions can be rated");
        if (session.scheduledEnd().isAfter(java.time.Instant.now()))
            throw error(HttpStatus.CONFLICT, "You can rate this session after its scheduled end time");
        if (store.find(sessionId, actor).isPresent())
            throw error(HttpStatus.CONFLICT, "You have already rated this session");
        UUID target = actor.equals(session.teacherId()) ? session.learnerId() : session.teacherId();
        if (target == null) throw error(HttpStatus.CONFLICT, "Your partner deleted their account, so this session can no longer be rated");
        String type = target.equals(session.teacherId()) ? "teacher" : "student";
        return store.insert(sessionId, actor, target, score, type, clean(comments));
    }

    private LearningSession participantSession(UUID actor, long id, boolean lock) {
        String query = "select * from learning_sessions where session_id=:id" + (lock ? " for update" : "");
        LearningSession session = db.sql(query).param("id", id).query((rs, row) -> new LearningSession(
            rs.getLong("session_id"), rs.getLong("match_request_id"), rs.getObject("proposed_by", UUID.class),
            rs.getObject("teacher_id", UUID.class), rs.getObject("learner_id", UUID.class),
            rs.getTimestamp("scheduled_start").toInstant(), rs.getTimestamp("scheduled_end").toInstant(),
            com.sparkz.sparkz.sessions.SessionMode.from(rs.getString("mode")), rs.getString("location"),
            rs.getString("meeting_url"), com.sparkz.sparkz.sessions.SessionStatus.from(rs.getString("status")),
            rs.getTimestamp("created_at").toInstant(), rs.getString("message"))).optional()
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Session not found"));
        if (!actor.equals(session.teacherId()) && !actor.equals(session.learnerId()))
            throw error(HttpStatus.NOT_FOUND, "Session not found");
        return session;
    }

    private static String clean(String value) {
        if (value == null || value.isBlank()) return null;
        String cleaned = value.strip();
        if (cleaned.length() > 2000) throw error(HttpStatus.BAD_REQUEST, "Comments must be 2000 characters or fewer");
        return cleaned;
    }
    private static ResponseStatusException error(HttpStatus status, String detail) {
        return new ResponseStatusException(status, detail);
    }
}
