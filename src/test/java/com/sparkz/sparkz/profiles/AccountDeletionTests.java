package com.sparkz.sparkz.profiles;

import com.sparkz.sparkz.notifications.NotificationService;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * DELETE /api/profiles/me. A (Alex) teaches B (Sam) Java: one finished session with a review each way,
 * one upcoming session, and a pending request to A from C (Casey).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AccountDeletionTests {
    static final UUID A = new UUID(0, 1), B = new UUID(0, 2), C = new UUID(0, 3);
    @Autowired MockMvc mvc;
    @Autowired JdbcClient db;
    @Autowired NotificationService notifications;
    long match, pastSession, upcomingSession, pendingRequest;

    @BeforeEach void history() {
        db.sql("update profiles set username = 'Alex' where user_id = :a").param("a", A).update();
        db.sql("update profiles set username = 'Sam' where user_id = :b").param("b", B).update();
        db.sql("insert into profiles(user_id, username, onboarding_completed, school_name) values (:c, 'Casey', true, 'Demo University')")
            .param("c", C).update();
        db.sql("insert into user_skills values (:c, 1, 'learn')").param("c", C).update();
        db.sql("insert into profile_available_days values (:a, 1)").param("a", A).update();
        db.sql("insert into profile_available_slots(user_id, day_of_week, start_time, end_time) values (:a, 1, time '09:00', time '10:00')")
            .param("a", A).update();

        match = insertMatch(A, B, "accepted");
        pendingRequest = insertMatch(C, A, "pending");
        pastSession = insertSession(A, "- interval '3' hour", "- interval '2' hour");
        upcomingSession = insertSession(B, "+ interval '2' day", "+ interval '50' hour");
        db.sql("insert into reviews(session_id, author_uid, target_uid, score, review_type) values (:s, :a, :b, 5, 'student')")
            .param("s", pastSession).param("a", A).param("b", B).update();
        db.sql("insert into reviews(session_id, author_uid, target_uid, score, review_type) values (:s, :b, :a, 4, 'teacher')")
            .param("s", pastSession).param("a", A).param("b", B).update();
    }

    @Test void deletingRequiresTypedConfirmation() throws Exception {
        mvc.perform(delete("/api/profiles/me").with(user(A.toString())).with(csrf()))
            .andExpect(status().isBadRequest());
        mvc.perform(delete("/api/profiles/me?confirmation=delete").with(user(A.toString())).with(csrf()))
            .andExpect(status().isBadRequest());
        assertThat(count("select count(*) from profiles where user_id = :u", A)).isEqualTo(1);
        assertThat(sessionStatus(upcomingSession)).isEqualTo("accepted");
    }

    @Test void theAccountAndItsOwnDataAreGone() throws Exception {
        deleteAccount(A).andExpect(status().isNoContent());

        mvc.perform(get("/api/profiles/me").with(user(A.toString()))).andExpect(status().isNotFound());
        deleteAccount(A).andExpect(status().isNotFound());
        for (String table : new String[] {"profiles", "user_skills", "profile_available_days", "profile_available_slots"})
            assertThat(count("select count(*) from " + table + " where user_id = :u", A)).as(table).isZero();
        assertThat(count("select count(*) from notifications where recipient_id = :u", A)).isZero();
        // Gone from browsing for everyone else.
        mvc.perform(get("/api/discovery/" + A).with(user(B.toString()))).andExpect(status().isNotFound());
    }

    @Test void upcomingSessionsAndPendingRequestsAreCanceledAndTheOtherPersonIsTold() throws Exception {
        deleteAccount(A).andExpect(status().isNoContent());

        assertThat(sessionStatus(upcomingSession)).isEqualTo("canceled");
        var alert = notifications.mailbox(B).get(0);
        assertThat(alert.notifEventType()).isEqualTo("session_canceled");
        assertThat(alert.message()).isEqualTo("Alex deleted their Sparkz account, so the learning session for Java was canceled.");
        assertThat(alert.learningSessionId()).isEqualTo(upcomingSession);
        assertThat(notifications.unreadCount(B)).isEqualTo(1);

        assertThat(db.sql("select status from match_requests where request_id = :id").param("id", pendingRequest)
            .query(String.class).single()).isEqualTo("canceled");
        assertThat(notifications.mailbox(C).get(0).message())
            .isEqualTo("Alex deleted their Sparkz account, so the match request for Java was canceled.");
    }

    @Test void sharedHistoryStaysForTheOtherPersonAsDeletedUser() throws Exception {
        deleteAccount(A).andExpect(status().isNoContent());

        mvc.perform(get("/api/learning-sessions").with(user(B.toString())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.sessions[0].id").value(pastSession))
            .andExpect(jsonPath("$.sessions[0].teacherId").doesNotExist())
            .andExpect(jsonPath("$.sessions[0].proposedBy").doesNotExist())
            .andExpect(jsonPath("$.sessions[0].learnerId").value(B.toString()));
        mvc.perform(get("/api/learning-sessions?direction=incoming").with(user(B.toString())))
            .andExpect(jsonPath("$.total").value(1)); // The past session A proposed is still incoming for B.
        mvc.perform(get("/api/match-requests?direction=incoming").with(user(B.toString())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(match))
            .andExpect(jsonPath("$[0].senderId").doesNotExist())
            .andExpect(jsonPath("$[0].status").value("Accepted"));
        // Browsing still works for someone with a match whose other side is gone.
        mvc.perform(get("/api/discovery").with(user(B.toString()))).andExpect(status().isOk());

        // The review A gave stays (author removed); the review A received is deleted.
        assertThat(count("select count(*) from reviews where target_uid = :u and author_uid is null", B)).isEqualTo(1);
        assertThat(count("select count(*) from reviews where target_uid = :u", A)).isZero();
    }

    @Test void nothingNewCanBeDoneWithADeletedPartner() throws Exception {
        deleteAccount(A).andExpect(status().isNoContent());

        mvc.perform(get("/api/reviews/sessions/" + pastSession).with(user(B.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.eligible").value(false));
        mvc.perform(post("/api/reviews/sessions/" + pastSession).with(user(B.toString())).with(csrf())
                .contentType("application/json").content("{\"score\":5}"))
            .andExpect(status().isConflict());
        mvc.perform(post("/api/learning-sessions").with(user(B.toString())).with(csrf())
                .contentType("application/json").content("{\"matchRequestId\":" + match + ",\"teacherId\":\"" + B
                    + "\",\"scheduledStart\":\"2099-01-01T10:00:00Z\",\"scheduledEnd\":\"2099-01-01T11:00:00Z\","
                    + "\"mode\":\"online\",\"meetingUrl\":\"https://meet.example.test/x\"}"))
            .andExpect(status().isConflict());
    }

    @Test void blocksEitherWayAreRemoved() throws Exception {
        db.sql("insert into blocked_users(blocker_id, blocked_id) values (:b, :a)").param("a", A).param("b", B).update();
        db.sql("insert into blocked_users(blocker_id, blocked_id) values (:a, :c)").param("a", A).param("c", C).update();
        deleteAccount(A).andExpect(status().isNoContent());
        assertThat(db.sql("select count(*) from blocked_users").query(Long.class).single()).isZero();
    }

    @Test void historyIsRemovedOnceBothPeopleHaveDeleted() throws Exception {
        deleteAccount(A).andExpect(status().isNoContent());
        deleteAccount(B).andExpect(status().isNoContent());
        assertThat(db.sql("select count(*) from learning_sessions").query(Long.class).single()).isZero();
        assertThat(count("select count(*) from match_requests where request_id = :u", match)).isZero();
        assertThat(db.sql("select count(*) from reviews").query(Long.class).single()).isZero();
        // C's canceled request from A stays for C.
        assertThat(count("select count(*) from match_requests where request_id = :u", pendingRequest)).isEqualTo(1);
    }

    @Test void otherAccountsAreUntouched() throws Exception {
        deleteAccount(A).andExpect(status().isNoContent());
        mvc.perform(get("/api/profiles/me").with(user(B.toString()))).andExpect(status().isOk());
        assertThat(count("select count(*) from user_skills where user_id = :u", B)).isEqualTo(1);
    }

    private ResultActions deleteAccount(UUID user) throws Exception {
        return mvc.perform(delete("/api/profiles/me?confirmation=DELETE").with(user(user.toString())).with(csrf()));
    }

    private long insertMatch(UUID sender, UUID receiver, String status) {
        db.sql("insert into match_requests(sender_id, receiver_id, skill_id, status) values (:s, :r, 1, :status)")
            .param("s", sender).param("r", receiver).param("status", status).update();
        return db.sql("select max(request_id) from match_requests").query(Long.class).single();
    }

    /** A teaches B in an accepted session on {@link #match}, proposed by {@code proposer}. */
    private long insertSession(UUID proposer, String startOffset, String endOffset) {
        db.sql("insert into learning_sessions(match_request_id, proposed_by, teacher_id, learner_id, scheduled_start, scheduled_end, mode, meeting_url, status) "
                + "values (:match, :p, :a, :b, current_timestamp " + startOffset + ", current_timestamp " + endOffset
                + ", 'online', 'https://meet.example.test/x', 'accepted')")
            .param("match", match).param("p", proposer).param("a", A).param("b", B).update();
        return db.sql("select max(session_id) from learning_sessions").query(Long.class).single();
    }

    private String sessionStatus(long session) {
        return db.sql("select status from learning_sessions where session_id = :id").param("id", session).query(String.class).single();
    }

    private long count(String sql, Object id) {
        return db.sql(sql).param("u", id).query(Long.class).single();
    }
}
